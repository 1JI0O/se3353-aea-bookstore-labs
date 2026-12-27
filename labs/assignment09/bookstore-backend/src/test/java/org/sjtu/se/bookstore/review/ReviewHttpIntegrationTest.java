package org.sjtu.se.bookstore.review;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.CreateCollectionOptions;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.ValidationOptions;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.sjtu.se.bookstore.HttpIntegrationTest;
import org.sjtu.se.bookstore.document.Review;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.entity.User;
import org.sjtu.se.bookstore.repository.BookRepository;
import org.sjtu.se.bookstore.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Review endpoints end to end against a real MongoDB (docker compose, port 27019). Uses its own
 * database bookstore_assignment9_test, whose reviews collection gets the same $jsonSchema validator
 * and indexes as the real one, so every document written by the application is checked by the
 * server-side schema. Skipped when MongoDB is not running or 01-init-reviews.js has not been run.
 */
@HttpIntegrationTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ReviewHttpIntegrationTest {

    private static final String SOURCE_DB = "bookstore_assignment9";

    @LocalServerPort int port;
    @Autowired UserRepository users;
    @Autowired BookRepository books;
    @Autowired MongoTemplate mongoTemplate;
    @Autowired MongoClient mongoClient;
    @Autowired ObjectMapper mapper;
    private final HttpClient client = HttpClient.newHttpClient();

    private Long bookId;
    private Long quietBookId;
    private String alice;
    private String bob;
    private String admin;
    private String reviewId;

    @BeforeAll
    void prepare() throws Exception {
        assumeTrue(mongoReachable(), "MongoDB on " + mongoTemplate.getDb().getName() + " is not reachable");
        assertThat(mongoTemplate.getDb().getName()).isEqualTo("bookstore_assignment9_test");
        Document source = mongoClient.getDatabase(SOURCE_DB).listCollections()
                .filter(new Document("name", Review.COLLECTION)).first();
        assumeTrue(source != null, "run scripts/init-mongo.py first so the validator can be copied");
        copyCollection(source);

        alice = register("review-alice", "CUSTOMER");
        bob = register("review-bob", "CUSTOMER");
        admin = register("review-admin", "ADMIN");
        bookId = saveBook("MongoDB 权威指南");
        quietBookId = saveBook("没有评论的书");
    }

    @AfterAll
    void dropTestDatabase() {
        if (mongoReachable()) {
            mongoTemplate.getDb().drop();
        }
    }

    @Test
    @Order(1)
    void createReviewStoresNestedDocumentWithBsonTypesOfTheSchema() throws Exception {
        var created = send("POST", "/api/v1/books/" + bookId + "/reviews", alice,
                Map.of("rating", 5, "content", "  嵌套文档很适合评论  "));
        assertThat(created.statusCode()).isEqualTo(201);
        JsonNode review = mapper.readTree(created.body());
        reviewId = review.path("id").asText();
        assertThat(review.path("content").asText()).isEqualTo("嵌套文档很适合评论");
        assertThat(review.path("reviewer").path("username").asText()).isEqualTo("review-alice");
        assertThat(review.path("bookTitle").asText()).isEqualTo("MongoDB 权威指南");
        assertThat(review.path("replies").isArray()).isTrue();

        Document stored = rawReview(reviewId);
        assertThat(stored.get("bookId")).isInstanceOf(Long.class);
        assertThat(stored.get("rating")).isInstanceOf(Integer.class);
        assertThat(stored.get("reviewer", Document.class).get("userId")).isInstanceOf(Long.class);
        assertThat(stored).doesNotContainKey("_class");
    }

    @Test
    @Order(2)
    void repliesArePushedIntoTheReviewDocument() throws Exception {
        var first = send("POST", "/api/v1/reviews/" + reviewId + "/replies", bob, Map.of("content", "同意"));
        assertThat(first.statusCode()).isEqualTo(201);
        var second = send("POST", "/api/v1/reviews/" + reviewId + "/replies", alice,
                Map.of("content", "谢谢", "replyTo", "review-bob"));
        assertThat(second.statusCode()).isEqualTo(201);
        JsonNode replies = mapper.readTree(second.body()).path("replies");
        assertThat(replies).hasSize(2);
        assertThat(replies.get(1).path("replyTo").asText()).isEqualTo("review-bob");
        assertThat(ObjectId.isValid(replies.get(0).path("replyId").asText())).isTrue();

        var stranger = send("POST", "/api/v1/reviews/" + reviewId + "/replies", bob,
                Map.of("content", "@路人", "replyTo", "nobody"));
        assertThat(stranger.statusCode()).isEqualTo(400);
        assertThat(rawReview(reviewId).getList("replies", Document.class)).hasSize(2);
    }

    @Test
    @Order(3)
    void statsComeFromThePipelineAndCountReviewsWithoutReplies() throws Exception {
        // bob: rating 2 and no replies. A naive $unwind would drop it (and weight alice's 5 twice).
        assertThat(send("POST", "/api/v1/books/" + bookId + "/reviews", bob,
                Map.of("rating", 2, "content", "一般")).statusCode()).isEqualTo(201);

        JsonNode stats = mapper.readTree(get("/api/v1/books/" + bookId + "/reviews/stats", bob).body());
        assertThat(stats.path("reviewCount").asLong()).isEqualTo(2);
        assertThat(stats.path("averageRating").asDouble()).isEqualTo(3.5);
        assertThat(stats.path("totalReplies").asLong()).isEqualTo(2);

        JsonNode empty = mapper.readTree(get("/api/v1/books/" + quietBookId + "/reviews/stats", bob).body());
        assertThat(empty.path("reviewCount").asLong()).isZero();
        assertThat(empty.path("averageRating").isNull()).isTrue();
        assertThat(empty.path("totalReplies").asLong()).isZero();
    }

    @Test
    @Order(4)
    void invalidOrDuplicateReviewsAreRejected() throws Exception {
        assertThat(send("POST", "/api/v1/books/" + bookId + "/reviews", alice,
                Map.of("rating", 4, "content", "再评一次")).statusCode()).isEqualTo(409);
        assertThat(send("POST", "/api/v1/books/" + quietBookId + "/reviews", alice,
                Map.of("rating", 6, "content", "超出范围")).statusCode()).isEqualTo(400);
        assertThat(send("POST", "/api/v1/books/" + quietBookId + "/reviews", alice,
                Map.of("rating", 3, "content", "   ")).statusCode()).isEqualTo(400);
        assertThat(send("POST", "/api/v1/books/999999/reviews", alice,
                Map.of("rating", 3, "content", "不存在的书")).statusCode()).isEqualTo(404);
        assertThat(send("POST", "/api/v1/reviews/not-an-id/replies", alice,
                Map.of("content", "x")).statusCode()).isEqualTo(404);
        assertThat(get("/api/v1/books/" + bookId + "/reviews", null).statusCode()).isEqualTo(401);
    }

    @Test
    @Order(5)
    void adminSeesTheRenderedPipelineAndIndexUse() throws Exception {
        assertThat(get("/api/v1/admin/reviews/pipeline?bookId=" + bookId, alice).statusCode()).isEqualTo(403);
        var response = get("/api/v1/admin/reviews/pipeline?bookId=" + bookId, admin);
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = mapper.readTree(response.body());
        assertThat(body.path("pipeline")).extracting(stage -> stage.fieldNames().next())
                .containsExactly("$match", "$unwind", "$group", "$group", "$project");
        assertThat(body.path("result").get(0).path("averageRating").asDouble()).isEqualTo(3.5);
        assertThat(body.path("plan").path("indexName").asText()).isEqualTo("idx_reviews_book_created");
    }

    @Test
    @Order(6)
    void onlyAuthorOrAdminMayDelete() throws Exception {
        JsonNode list = mapper.readTree(get("/api/v1/books/" + bookId + "/reviews", bob).body());
        assertThat(list).hasSize(2);
        assertThat(list.get(0).path("reviewer").path("username").asText())
                .as("newest review first").isEqualTo("review-bob");
        JsonNode replies = list.get(1).path("replies");
        String alicesReply = replies.get(1).path("replyId").asText();
        String bobsReply = replies.get(0).path("replyId").asText();

        assertThat(send("DELETE", "/api/v1/reviews/" + reviewId + "/replies/" + alicesReply, bob, null)
                .statusCode()).isEqualTo(403);
        assertThat(send("DELETE", "/api/v1/reviews/" + reviewId + "/replies/" + bobsReply, bob, null)
                .statusCode()).isEqualTo(200);
        assertThat(send("DELETE", "/api/v1/reviews/" + reviewId + "/replies/" + alicesReply, admin, null)
                .statusCode()).isEqualTo(200);
        assertThat(rawReview(reviewId).getList("replies", Document.class)).isEmpty();

        assertThat(send("DELETE", "/api/v1/reviews/" + reviewId, bob, null).statusCode()).isEqualTo(403);
        assertThat(send("DELETE", "/api/v1/reviews/" + reviewId, alice, null).statusCode()).isEqualTo(200);
        assertThat(rawReview(reviewId)).isNull();
    }

    // ---------- helpers ----------

    private boolean mongoReachable() {
        try {
            mongoTemplate.executeCommand(new Document("ping", 1));
            return true;
        } catch (RuntimeException exception) {
            return false;
        }
    }

    /** Recreates reviews in the test database with the validator and indexes of the real collection. */
    private void copyCollection(Document source) {
        MongoDatabase target = mongoTemplate.getDb();
        target.drop();
        Document validator = source.get("options", Document.class).get("validator", Document.class);
        target.createCollection(Review.COLLECTION, new CreateCollectionOptions()
                .validationOptions(new ValidationOptions().validator(validator)));
        for (Document index : mongoClient.getDatabase(SOURCE_DB).getCollection(Review.COLLECTION).listIndexes()) {
            if ("_id_".equals(index.getString("name"))) {
                continue;
            }
            target.getCollection(Review.COLLECTION).createIndex(index.get("key", Document.class),
                    new IndexOptions().name(index.getString("name")).unique(index.getBoolean("unique", false)));
        }
    }

    private Document rawReview(String id) {
        return mongoTemplate.getCollection(Review.COLLECTION).find(new Document("_id", new ObjectId(id))).first();
    }

    private String register(String username, String role) throws Exception {
        User user = new User();
        user.setUsername(username);
        user.setPassword("secret1");
        user.setRole(role);
        user.setEnabled(true);
        users.save(user);
        var login = send("POST", "/api/v1/users/login", null, Map.of("username", username, "password", "secret1"));
        return mapper.readTree(login.body()).path("data").path("accessToken").asText();
    }

    private Long saveBook(String title) {
        Book book = new Book();
        book.setTitle(title);
        book.setAuthor("Test");
        book.setPrice(new BigDecimal("59.00"));
        book.setStock(5);
        return books.save(book).getId();
    }

    private HttpResponse<String> get(String path, String bearer) throws Exception {
        return send("GET", path, bearer, null);
    }

    private HttpResponse<String> send(String method, String path, String bearer, Object body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)));
        if (bearer != null) {
            builder.header("Authorization", "Bearer " + bearer);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}

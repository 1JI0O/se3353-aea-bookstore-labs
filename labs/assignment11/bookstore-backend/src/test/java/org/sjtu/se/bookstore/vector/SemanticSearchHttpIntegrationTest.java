package org.sjtu.se.bookstore.vector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.sjtu.se.bookstore.HttpIntegrationTest;
import org.sjtu.se.bookstore.dto.VectorCollectionStatus;
import org.sjtu.se.bookstore.entity.User;
import org.sjtu.se.bookstore.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Spring Boot HTTP 集成测试：验证 JWT 鉴权、参数校验，以及当本地 Milvus + Ollama
 * 就绪时的端到端语义检索与标量元数据过滤（Metadata Filtering）。
 */
@HttpIntegrationTest
class SemanticSearchHttpIntegrationTest {

    @LocalServerPort
    int port;

    @Autowired
    UserRepository userRepository;

    @Autowired
    MilvusVectorStore milvusVectorStore;

    @Autowired
    ObjectMapper mapper;

    private final HttpClient client = HttpClient.newHttpClient();
    private String customerToken;
    private String adminToken;
    private boolean liveMilvusReady;

    @BeforeAll
    void setupUsersAndProbeMilvus() throws Exception {
        ensureUser("vec_customer", "CUSTOMER");
        ensureUser("vec_admin", "ADMIN");
        customerToken = login("vec_customer", "123456");
        adminToken = login("vec_admin", "123456");

        try {
            VectorCollectionStatus status = milvusVectorStore.getCollectionStatus();
            liveMilvusReady = status.available() && status.collectionExists() && status.loaded() && status.entityCount() >= 10;
        } catch (Exception ignored) {
            liveMilvusReady = false;
        }
    }

    @Test
    void semanticSearchRequiresJwtAndValidatesQueryParameters() throws Exception {
        HttpResponse<String> unauth = get("/api/books/semantic-search?query=test", null);
        assertThat(unauth.statusCode()).isEqualTo(401);

        HttpResponse<String> blank = get("/api/books/semantic-search?query=%20%20", customerToken);
        assertThat(blank.statusCode()).isEqualTo(400);

        HttpResponse<String> invalidTopK = get("/api/books/semantic-search?query=test&topK=99", customerToken);
        assertThat(invalidTopK.statusCode()).isEqualTo(400);

        HttpResponse<String> invalidPrice = get("/api/books/semantic-search?query=test&minPrice=100&maxPrice=50", customerToken);
        assertThat(invalidPrice.statusCode()).isEqualTo(400);

        HttpResponse<String> forbiddenSync = post("/api/admin/books/vectors/sync", customerToken);
        assertThat(forbiddenSync.statusCode()).isEqualTo(403);
    }

    @Test
    void liveMilvusStatusReportsBookVectorsHnswCosineCollection() throws Exception {
        assumeTrue(liveMilvusReady, "Skipping live Milvus assertion: Milvus collection book_vectors is not ready.");

        HttpResponse<String> resp = get("/api/books/semantic-search/status", customerToken);
        assertThat(resp.statusCode()).isEqualTo(200);
        JsonNode json = mapper.readTree(resp.body());
        assertThat(json.path("collectionName").asText()).isEqualTo("book_vectors");
        assertThat(json.path("collectionExists").asBoolean()).isTrue();
        assertThat(json.path("loaded").asBoolean()).isTrue();
        assertThat(json.path("indexType").asText()).isEqualTo("HNSW");
        assertThat(json.path("metricType").asText()).isEqualTo("COSINE");
        assertThat(json.path("entityCount").asLong()).isGreaterThanOrEqualTo(10L);
    }

    @Test
    void liveSemanticSearchRecallsThreeBodyAndAppliesMetadataFilter() throws Exception {
        assumeTrue(liveMilvusReady, "Skipping live Milvus assertion: Milvus collection book_vectors is not ready.");

        String scifiQuery = URLEncoder.encode("讲述宇宙文明生存博弈的硬核科幻", StandardCharsets.UTF_8);
        HttpResponse<String> scifiResp = get("/api/books/semantic-search?query=" + scifiQuery + "&topK=5", customerToken);
        assertThat(scifiResp.statusCode()).isEqualTo(200);
        JsonNode scifiJson = mapper.readTree(scifiResp.body());
        assertThat(scifiJson.path("metricType").asText()).isEqualTo("COSINE");
        assertThat(scifiJson.path("items").size()).isGreaterThanOrEqualTo(1);
        assertThat(scifiJson.path("items").get(0).path("title").asText()).isEqualTo("三体");
        assertThat(scifiJson.path("items").get(0).path("score").asDouble()).isGreaterThan(0.5);

        String techQuery = URLEncoder.encode("想看一本关于分布式系统底层原理的经典技术书", StandardCharsets.UTF_8);
        String cat = URLEncoder.encode("计算机科学", StandardCharsets.UTF_8);
        HttpResponse<String> filteredResp = get(
                "/api/books/semantic-search?query=" + techQuery + "&category=" + cat + "&maxPrice=130&topK=5",
                customerToken
        );
        assertThat(filteredResp.statusCode()).isEqualTo(200);
        JsonNode filteredJson = mapper.readTree(filteredResp.body());
        assertThat(filteredJson.path("filterExpression").asText())
                .isEqualTo("category == \"计算机科学\" and price <= 130");
        assertThat(filteredJson.path("items").size()).isGreaterThanOrEqualTo(1);
        assertThat(filteredJson.path("items").get(0).path("title").asText()).isEqualTo("数据密集型应用系统设计");
        for (JsonNode item : filteredJson.path("items")) {
            assertThat(item.path("category").asText()).isEqualTo("计算机科学");
            assertThat(item.path("price").asDouble()).isLessThanOrEqualTo(130.0);
        }
    }

    private void ensureUser(String username, String role) {
        if (userRepository.findByUsername(username).isEmpty()) {
            User user = new User();
            user.setUsername(username);
            user.setPassword("123456");
            user.setRole(role);
            user.setEnabled(true);
            userRepository.save(user);
        }
    }

    private String login(String username, String password) throws Exception {
        String body = mapper.writeValueAsString(Map.of("username", username, "password", password));
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/users/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(resp.statusCode()).isEqualTo(200);
        return mapper.readTree(resp.body()).path("data").path("accessToken").asText();
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET();
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .POST(HttpRequest.BodyPublishers.noBody());
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}

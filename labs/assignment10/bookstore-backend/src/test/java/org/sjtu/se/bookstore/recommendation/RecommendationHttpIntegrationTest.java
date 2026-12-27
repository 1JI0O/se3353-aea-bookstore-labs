package org.sjtu.se.bookstore.recommendation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.sjtu.se.bookstore.HttpIntegrationTest;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.entity.User;
import org.sjtu.se.bookstore.graph.node.BookNode;
import org.sjtu.se.bookstore.graph.node.UserNode;
import org.sjtu.se.bookstore.graph.repository.BookGraphRepository;
import org.sjtu.se.bookstore.graph.repository.UserGraphRepository;
import org.sjtu.se.bookstore.repository.BookRepository;
import org.sjtu.se.bookstore.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 端到端集成测试：连接真实 Neo4j（通过 Bolt），使用独立前缀的隔离测试子图，
 * 验证 @Node / @Relationship / Neo4jRepository / @Query 1~2 度推荐、WHERE NOT 过滤、
 * 3 度好友排除、多路径好友去重、REST API 与权限校验；测试结束后自动清理测试子图。
 */
@HttpIntegrationTest
class RecommendationHttpIntegrationTest {

    private static final String PREFIX = "itest_a10_";
    private static final long BASE_BOOK_ID = 9000L;

    @LocalServerPort
    int port;

    @Autowired
    Driver neo4jDriver;

    @Autowired
    BookGraphRepository bookGraphRepository;

    @Autowired
    UserGraphRepository userGraphRepository;

    @Autowired
    UserRepository userRepository;

    @Autowired
    BookRepository bookRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    ObjectMapper mapper;

    private final HttpClient client = HttpClient.newHttpClient();
    private boolean neo4jAvailable;
    private String meToken;
    private String adminToken;
    private Long meUserId;
    private Long book1Id;
    private Long book2Id;
    private Long book3Id;
    private Long book4Id;
    private Long book5Id;

    @BeforeAll
    void setupIsolatedGraph() throws Exception {
        try {
            neo4jDriver.verifyConnectivity();
            neo4jAvailable = true;
        } catch (Exception ignored) {
            neo4jAvailable = false;
            return;
        }

        cleanupTestSubgraph();

        // 在 H2 中写入对应的测试用户和图书（ID 从 9001 起，与真实示例图谱 1~6 完全隔离）
        jdbcTemplate.execute("ALTER TABLE books ALTER COLUMN id RESTART WITH " + (BASE_BOOK_ID + 1));
        meUserId = ensureUser(PREFIX + "me", "CUSTOMER").getId();
        ensureUser(PREFIX + "admin", "ADMIN");
        book1Id = saveBook("测试已购图书", "作者A", "40.00");
        book2Id = saveBook("测试热门书(3好友)", "作者B", "50.00");
        book3Id = saveBook("测试次热书(2好友)", "作者C", "60.00");
        book4Id = saveBook("测试冷门书(1好友)", "作者D", "70.00");
        book5Id = saveBook("测试3度好友独享书", "作者E", "80.00");
        assertThat(book1Id).isGreaterThanOrEqualTo(BASE_BOOK_ID);

        // 通过 Spring Data Neo4j (UserGraphRepository / @Node / @Relationship) 写入隔离测试子图
        BookNode b1 = new BookNode(book1Id, "测试已购图书", "作者A", "计算机科学");
        BookNode b2 = new BookNode(book2Id, "测试热门书(3好友)", "作者B", "科幻小说");
        BookNode b3 = new BookNode(book3Id, "测试次热书(2好友)", "作者C", "历史社科");
        BookNode b4 = new BookNode(book4Id, "测试冷门书(1好友)", "作者D", "文学小说");
        BookNode b5 = new BookNode(book5Id, "测试3度好友独享书", "作者E", "计算机科学");
        bookGraphRepository.saveAll(List.of(b1, b2, b3, b4, b5));

        UserNode uMe = new UserNode(PREFIX + "me", meUserId, "Me");
        UserNode uF1a = new UserNode(PREFIX + "f1a", 9001L, "F1a");
        UserNode uF1b = new UserNode(PREFIX + "f1b", 9002L, "F1b");
        UserNode uF2shared = new UserNode(PREFIX + "f2shared", 9003L, "F2shared");
        UserNode uF3 = new UserNode(PREFIX + "f3", 9004L, "F3");

        // 1度好友：f1a, f1b；2度好友：f2shared（经 f1a 和 f1b 两条路径可达）；3度好友：f3（经 f2shared）
        uMe.getFriends().add(uF1a);
        uMe.getFriends().add(uF1b);
        uF1a.getFriends().add(uF2shared);
        uF1b.getFriends().add(uF2shared);
        uF2shared.getFriends().add(uF3);

        // 购书记录
        uMe.getPurchasedBooks().add(b1);
        uF1a.getPurchasedBooks().addAll(List.of(b1, b2, b3, b4));
        uF1b.getPurchasedBooks().addAll(List.of(b2, b3));
        uF2shared.getPurchasedBooks().add(b2);
        uF3.getPurchasedBooks().add(b5);

        userGraphRepository.saveAll(List.of(uMe, uF1a, uF1b, uF2shared, uF3));

        meToken = loginAndGetToken(PREFIX + "me", "123456");
        adminToken = loginAndGetToken(PREFIX + "admin", "123456");
    }

    @AfterAll
    void tearDownIsolatedGraph() {
        if (neo4jAvailable) {
            cleanupTestSubgraph();
        }
    }

    @Test
    void multiHopRecommendationFiltersPurchasedExcludesThirdDegreeDeduplicatesAndSortsDesc() throws Exception {
        assumeTrue(neo4jAvailable, "Neo4j is not running on bolt://localhost:7687; skipping live graph test");

        // 测试 GET /api/recommend/books（题目示例路径）
        var response = get("/api/recommend/books", meToken);
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode list = mapper.readTree(response.body());

        // 期望返回 3 本：book2(3) > book3(2) > book4(1)
        // book1 已购被 WHERE NOT 过滤；book5 仅 3 度好友 f3 买过被 *1..2 排除
        assertThat(list).hasSize(3);

        JsonNode first = list.get(0);
        assertThat(first.path("bookId").asLong()).isEqualTo(book2Id);
        assertThat(first.path("title").asText()).isEqualTo("测试热门书(3好友)");
        assertThat(first.path("author").asText()).isEqualTo("作者B");
        assertThat(first.path("purchaseCount").asLong()).isEqualTo(3L);
        assertThat(first.path("directFriendCount").asLong()).isEqualTo(2L);
        assertThat(first.path("secondDegreeFriendCount").asLong()).isEqualTo(1L);

        JsonNode second = list.get(1);
        assertThat(second.path("bookId").asLong()).isEqualTo(book3Id);
        assertThat(second.path("purchaseCount").asLong()).isEqualTo(2L);

        JsonNode third = list.get(2);
        assertThat(third.path("bookId").asLong()).isEqualTo(book4Id);
        assertThat(third.path("purchaseCount").asLong()).isEqualTo(1L);
    }

    @Test
    void overviewReturnsSocialCirclePurchasedFilterAndCypherQuery() throws Exception {
        assumeTrue(neo4jAvailable, "Neo4j is not running; skipping live graph test");

        // 同时验证 /api/v1/recommend/overview 别名路径
        var response = get("/api/v1/recommend/overview", meToken);
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = mapper.readTree(response.body());

        assertThat(body.path("username").asText()).isEqualTo(PREFIX + "me");
        assertThat(body.path("directFriends")).hasSize(2);
        assertThat(body.path("secondDegreeFriends")).hasSize(1);
        assertThat(body.path("secondDegreeFriends").get(0).asText()).isEqualTo(PREFIX + "f2shared");
        assertThat(body.path("purchasedBooks")).hasSize(1);
        assertThat(body.path("purchasedBooks").get(0).path("bookId").asLong()).isEqualTo(book1Id);
        assertThat(body.path("recommendations")).hasSize(3);
        assertThat(body.path("cypherQuery").asText()).contains("FRIEND_OF*1..2").contains("NOT (me)-[:PURCHASED]->(book)");
    }

    @Test
    void adminCanQueryOtherUsersRecommendationsAndLimitWorks() throws Exception {
        assumeTrue(neo4jAvailable, "Neo4j is not running; skipping live graph test");

        // 普通用户查他人应返回 403
        assertThat(get("/api/recommend/books?username=" + PREFIX + "f1a", meToken).statusCode()).isEqualTo(403);

        // 管理员查询 f1a：f3 是 f1a 的 2 度好友，因此 book5 应进入推荐列表
        var adminResp = get("/api/recommend/books?username=" + PREFIX + "f1a", adminToken);
        assertThat(adminResp.statusCode()).isEqualTo(200);
        JsonNode f1aRecs = mapper.readTree(adminResp.body());
        assertThat(f1aRecs).hasSize(1);
        assertThat(f1aRecs.get(0).path("bookId").asLong()).isEqualTo(book5Id);
        assertThat(f1aRecs.get(0).path("purchaseCount").asLong()).isEqualTo(1L);

        // limit 参数生效
        var limited = get("/api/recommend/books?limit=2", meToken);
        assertThat(limited.statusCode()).isEqualTo(200);
        assertThat(mapper.readTree(limited.body())).hasSize(2);
    }

    @Test
    void unauthenticatedRecommendRequestReturns401() throws Exception {
        assumeTrue(neo4jAvailable, "Neo4j is not running; skipping live graph test");
        assertThat(get("/api/recommend/books", null).statusCode()).isEqualTo(401);
    }

    private void cleanupTestSubgraph() {
        try (Session session = neo4jDriver.session()) {
            session.run("MATCH (u:User) WHERE u.username STARTS WITH $prefix DETACH DELETE u",
                    Map.of("prefix", PREFIX));
            session.run("MATCH (b:Book) WHERE b.bookId >= $baseId DETACH DELETE b",
                    Map.of("baseId", BASE_BOOK_ID));
        }
    }

    private User ensureUser(String username, String role) {
        return userRepository.findByUsername(username).orElseGet(() -> {
            User user = new User();
            user.setUsername(username);
            user.setPassword("123456");
            user.setRole(role);
            user.setEnabled(true);
            return userRepository.save(user);
        });
    }

    private Long saveBook(String title, String author, String price) {
        Book book = new Book();
        book.setTitle(title);
        book.setAuthor(author);
        book.setPrice(new BigDecimal(price));
        book.setStock(20);
        return bookRepository.save(book).getId();
    }

    private String loginAndGetToken(String username, String password) throws Exception {
        var req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/users/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        mapper.writeValueAsString(Map.of("username", username, "password", password))))
                .build();
        var resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(resp.statusCode()).isEqualTo(200);
        return mapper.readTree(resp.body()).path("data").path("accessToken").asText();
    }

    private HttpResponse<String> get(String path, String bearer) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (bearer != null) {
            builder.header("Authorization", "Bearer " + bearer);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}

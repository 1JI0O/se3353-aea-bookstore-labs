package org.sjtu.se.bookstore.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.entity.User;
import org.sjtu.se.bookstore.repository.BookRepository;
import org.sjtu.se.bookstore.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.*;

/** Real sockets and embedded Tomcat; MockMvc cannot prove request threads are virtual. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:assignment4;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop",
        "security.jwt.secret=" + JwtServiceTest.SECRET, "security.jwt.issuer=test-issuer",
        "bookstore.query-delay-ms=50", "assistant.ai.api-key=not-used-in-http-tests"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StatelessHttpIntegrationTest {
    @LocalServerPort int port;
    @Autowired UserRepository users;
    @Autowired BookRepository books;
    @Autowired ObjectMapper mapper;
    private final HttpClient client = HttpClient.newHttpClient();
    private String token;
    private Long userId;
    private Long bookId;

    @BeforeAll
    void seedAndLogin() throws Exception {
        User user = new User(); user.setUsername("reader"); user.setPassword("123456");
        user.setRole("CUSTOMER"); user.setEnabled(true); userId = users.save(user).getId();
        User admin = new User(); admin.setUsername("admin"); admin.setPassword("admin123");
        admin.setRole("ADMIN"); admin.setEnabled(true); users.save(admin);
        Book book = new Book(); book.setTitle("Java 21"); book.setAuthor("Test");
        book.setPrice(new BigDecimal("21.00")); book.setStock(10); bookId = books.save(book).getId();
        var login = login("reader", "123456");
        assertThat(login.statusCode()).isEqualTo(200);
        assertThat(login.headers().allValues("Set-Cookie")).isEmpty();
        token = mapper.readTree(login.body()).path("data").path("accessToken").asText();
        assertThat(token.split("\\.")).hasSize(3);
    }

    @Test
    void missingMalformedTamperedExpiredAndWrongIssuerReturn401() throws Exception {
        assertUnauthorized(get("/api/books/" + bookId, null));
        assertUnauthorized(get("/api/books/" + bookId, "not-a-jwt"));
        String[] parts = token.split("\\.");
        parts[2] = (parts[2].startsWith("A") ? "B" : "A") + parts[2].substring(1);
        assertUnauthorized(get("/api/books/" + bookId, String.join(".", parts)));
        assertUnauthorized(get("/api/books/" + bookId, JwtServiceTest.signed(JwtServiceTest.SECRET,
                "test-issuer", Instant.now().minusSeconds(60), true)));
        assertUnauthorized(get("/api/books/" + bookId, JwtServiceTest.signed(JwtServiceTest.SECRET,
                "wrong-issuer", Instant.now().plusSeconds(60), true)));
        assertThat(login("reader", "wrong").statusCode()).isEqualTo(401);
    }

    @Test
    void bookLookupUsesVirtualThreadAndCorrectHttpStatus() throws Exception {
        var response = get("/api/books/" + bookId, token);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(mapper.readTree(response.body()).path("title").asText()).isEqualTo("Java 21");
        assertThat(response.headers().firstValue("X-Thread-Virtual")).contains("true");
        assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
        assertThat(get("/api/v1/books/" + bookId, token).statusCode()).isEqualTo(200);
        assertThat(get("/api/v1/book/" + bookId, token).statusCode()).isEqualTo(200);
        assertThat(get("/api/books/999999", token).statusCode()).isEqualTo(404);
    }

    @Test
    void identityNeverCreatesSessionAndCookieCannotAuthenticate() throws Exception {
        var runtime = get("/api/v1/runtime", token);
        JsonNode data = mapper.readTree(runtime.body());
        assertThat(data.path("virtual").asBoolean()).isTrue();
        assertThat(data.path("sessionCreated").asBoolean()).isFalse();
        assertThat(data.path("authenticatedUser").asText()).isEqualTo("reader");
        var cookieRequest = HttpRequest.newBuilder(uri("/api/books/" + bookId))
                .header("Cookie", "JSESSIONID=pretend-session").build();
        assertUnauthorized(client.send(cookieRequest, HttpResponse.BodyHandlers.ofString()));
    }

    @Test
    void customerCannotReadAdminOrOtherUserResourcesButAdminCanReadAdmin() throws Exception {
        assertThat(get("/api/v1/admin/orders", token).statusCode()).isEqualTo(403);
        assertThat(get("/api/admin/books", token).statusCode()).isEqualTo(403);
        assertThat(get("/api/v1/users", token).statusCode()).isEqualTo(403);
        assertThat(get("/api/v1/users/999/cart", token).statusCode()).isEqualTo(403);
        assertThat(get("/api/v1/users/" + userId + "/orders", token).statusCode()).isEqualTo(200);
        String adminToken = mapper.readTree(login("admin", "admin123").body()).path("data").path("accessToken").asText();
        assertThat(get("/api/v1/admin/orders", adminToken).statusCode()).isEqualTo(200);
    }

    @Test
    void corsPreflightAcceptsAuthorizationAndPatchWithoutToken() throws Exception {
        var request = HttpRequest.newBuilder(uri("/api/books/" + bookId))
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "PATCH")
                .header("Access-Control-Request-Headers", "Authorization,Content-Type").build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).contains("http://localhost:5173");
        // A 401 must also carry CORS headers, or browsers cannot read it and redirect to login.
        var missing = HttpRequest.newBuilder(uri("/api/books/" + bookId))
                .header("Origin", "http://localhost:5173").build();
        var rejected = client.send(missing, HttpResponse.BodyHandlers.ofString());
        assertThat(rejected.statusCode()).isEqualTo(401);
        assertThat(rejected.headers().firstValue("Access-Control-Allow-Origin")).contains("http://localhost:5173");
    }

    @Test
    void concurrentHttpRequestsAllRunOnVirtualThreads() throws Exception {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var tasks = IntStream.range(0, 40).mapToObj(i -> executor.submit(() -> get("/api/books/" + bookId, token))).toList();
            for (var task : tasks) {
                var response = task.get();
                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(response.headers().firstValue("X-Thread-Virtual")).contains("true");
            }
        }
    }

    private void assertUnauthorized(HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("WWW-Authenticate")).contains("Bearer");
        assertThat(mapper.readTree(response.body()).path("success").asBoolean()).isFalse();
    }

    private URI uri(String path) { return URI.create("http://127.0.0.1:" + port + path); }
    private HttpResponse<String> get(String path, String bearer) throws Exception {
        var builder = HttpRequest.newBuilder(uri(path));
        if (bearer != null) builder.header("Authorization", "Bearer " + bearer);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
    private HttpResponse<String> login(String username, String password) throws Exception {
        var request = HttpRequest.newBuilder(uri("/api/v1/users/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(
                        java.util.Map.of("username", username, "password", password)))).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}

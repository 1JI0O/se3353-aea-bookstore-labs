package org.sjtu.se.bookstore.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.sjtu.se.bookstore.HttpIntegrationTest;
import org.sjtu.se.bookstore.dto.OrderEvent;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.entity.User;
import org.sjtu.se.bookstore.repository.BookRepository;
import org.sjtu.se.bookstore.repository.OrderRepository;
import org.sjtu.se.bookstore.repository.UserRepository;
import org.sjtu.se.bookstore.service.OrderQueueService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.utils.KafkaTestUtils;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

/** POST /api/orders -> Kafka -> @KafkaListener -> SSE, end to end over real sockets. */
@HttpIntegrationTest
class OrderQueueIntegrationTest {

    @LocalServerPort int port;
    @Autowired UserRepository users;
    @Autowired BookRepository books;
    @Autowired OrderRepository orders;
    @Autowired OrderQueueService orderQueueService;
    @Autowired EmbeddedKafkaBroker broker;
    @Autowired ObjectMapper mapper;
    private final HttpClient client = HttpClient.newHttpClient();
    private Long buyerId;
    private String buyerToken;
    private String otherToken;

    @BeforeAll
    void seedAndLogin() throws Exception {
        buyerId = saveUser("buyer").getId();
        saveUser("other");
        buyerToken = login("buyer");
        otherToken = login("other");
    }

    @Test
    void postReturns202BeforeProcessingAndSsePushesSuccess() throws Exception {
        Long bookId = saveBook("促销书", 5);
        long start = System.nanoTime();
        HttpResponse<String> accepted = post("/api/orders", Map.of("bookId", bookId, "quantity", 2), buyerToken);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertThat(accepted.statusCode()).isEqualTo(202);
        JsonNode ticket = mapper.readTree(accepted.body()).path("data");
        String queueId = ticket.path("queueId").asText();
        assertThat(ticket.path("status").asText()).isEqualTo("QUEUED");
        assertThat(ticket.path("streamUrl").asText()).isEqualTo("/api/orders/" + queueId + "/stream");
        assertThat(accepted.headers().firstValue("Location")).contains("/api/orders/" + queueId);
        // The HTTP thread did not wait for the simulated stock deduction.
        assertThat(elapsedMs).isLessThan(HttpIntegrationTest.PROCESSING_DELAY_MS);

        List<SseEvent> events = readStream(queueId, buyerToken);
        assertThat(events).extracting(SseEvent::name).contains("processing").last().isEqualTo("succeeded");
        // Statuses arrive in order and only once, whichever of snapshot and push came first.
        assertThat(events).extracting(SseEvent::name).doesNotHaveDuplicates()
                .isSubsetOf("queued", "processing", "succeeded").isSortedAccordingTo(
                        Comparator.comparing(name -> List.of("queued", "processing", "succeeded").indexOf(name)));
        JsonNode result = events.get(events.size() - 1).data();
        assertThat(result.path("orderId").asLong()).isPositive();
        assertThat(result.path("orderNo").asText()).startsWith("ORD");
        assertThat(books.findById(bookId).orElseThrow().getStock()).isEqualTo(3);
        assertThat(get("/api/v1/users/" + buyerId + "/orders", buyerToken).body()).contains(result.path("orderNo").asText());
    }

    @Test
    void orderEventIsPublishedAsJsonKeyedByUser() throws Exception {
        Long bookId = saveBook("消息检查", 5);
        String queueId = mapper.readTree(post("/api/orders", Map.of("bookId", bookId, "quantity", 1), buyerToken)
                .body()).path("data").path("queueId").asText();

        Map<String, Object> props = KafkaTestUtils.consumerProps("test-verifier", "false", broker);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (Consumer<String, String> verifier = new DefaultKafkaConsumerFactory<>(props,
                new StringDeserializer(), new StringDeserializer()).createConsumer()) {
            broker.consumeFromAnEmbeddedTopic(verifier, "order-events");
            ConsumerRecord<String, String> record = null;
            long deadline = System.currentTimeMillis() + 10_000;
            while (record == null && System.currentTimeMillis() < deadline) {
                record = StreamSupport.stream(KafkaTestUtils.getRecords(verifier, Duration.ofSeconds(2)).spliterator(), false)
                        .filter(candidate -> candidate.value().contains(queueId))
                        .findFirst().orElse(null);
            }
            assertThat(record).isNotNull();
            assertThat(record.key()).isEqualTo(String.valueOf(buyerId));
            JsonNode json = mapper.readTree(record.value());
            assertThat(json.path("bookId").asLong()).isEqualTo(bookId);
            assertThat(json.path("submittedAt").isTextual()).isTrue();
        }
        assertThat(readStream(queueId, buyerToken)).last().extracting(SseEvent::name).isEqualTo("succeeded");
    }

    @Test
    void ordersBeyondStockFailAndTheReasonIsPushed() throws Exception {
        Long bookId = saveBook("限量一本", 1);
        String first = submit(Map.of("bookId", bookId, "quantity", 1));
        String second = submit(Map.of("bookId", bookId, "quantity", 1));

        assertThat(readStream(first, buyerToken)).last().extracting(SseEvent::name).isEqualTo("succeeded");
        List<SseEvent> rejected = readStream(second, buyerToken);
        assertThat(rejected).last().extracting(SseEvent::name).isEqualTo("failed");
        assertThat(rejected.get(rejected.size() - 1).data().path("message").asText()).isEqualTo("书籍库存不足");
        assertThat(books.findById(bookId).orElseThrow().getStock()).isZero();
    }

    @Test
    void cartCheckoutIsQueuedAndRemovesCartItemsOnSuccess() throws Exception {
        Long bookId = saveBook("购物车书", 4);
        JsonNode cart = mapper.readTree(post("/api/v1/users/" + buyerId + "/cart/items",
                Map.of("bookId", bookId, "quantity", 1), buyerToken).body());
        long itemId = StreamSupport.stream(cart.path("items").spliterator(), false)
                .filter(item -> item.path("bookId").asLong() == bookId)
                .findFirst().orElseThrow().path("id").asLong();

        String queueId = submit(Map.of("cartItemIds", List.of(itemId)));

        assertThat(readStream(queueId, buyerToken)).last().extracting(SseEvent::name).isEqualTo("succeeded");
        assertThat(get("/api/v1/users/" + buyerId + "/cart", buyerToken).body()).doesNotContain("购物车书");
    }

    @Test
    void lateSubscriberImmediatelyReceivesTheFinalResult() throws Exception {
        String queueId = submit(Map.of("bookId", saveBook("迟到订阅", 2), "quantity", 1));
        readStream(queueId, buyerToken);

        List<SseEvent> replay = readStream(queueId, buyerToken);
        assertThat(replay).extracting(SseEvent::name).containsExactly("succeeded");
        JsonNode status = mapper.readTree(get("/api/orders/" + queueId, buyerToken).body()).path("data");
        assertThat(status.path("status").asText()).isEqualTo("SUCCEEDED");
    }

    @Test
    void redeliveredEventDoesNotCreateASecondOrder() throws Exception {
        Long bookId = saveBook("重复投递", 5);
        String queueId = submit(Map.of("bookId", bookId, "quantity", 1));
        readStream(queueId, buyerToken);
        long ordersBefore = orders.count();

        orderQueueService.process(new OrderEvent(queueId, buyerId, bookId, 1, null, LocalDateTime.now()));

        assertThat(orders.count()).isEqualTo(ordersBefore);
        assertThat(books.findById(bookId).orElseThrow().getStock()).isEqualTo(4);
    }

    @Test
    void requestsAreAuthenticatedValidatedAndScopedToTheOwner() throws Exception {
        Long bookId = saveBook("权限检查", 5);
        assertThat(post("/api/orders", Map.of("bookId", bookId, "quantity", 1), null).statusCode()).isEqualTo(401);
        assertThat(post("/api/orders", Map.of(), buyerToken).statusCode()).isEqualTo(400);
        assertThat(post("/api/orders", Map.of("bookId", bookId, "quantity", 0), buyerToken).statusCode()).isEqualTo(400);
        assertThat(post("/api/orders", Map.of("cartItemIds", Arrays.asList(1L, null)), buyerToken)
                .statusCode()).isEqualTo(400);

        String queueId = submit(Map.of("bookId", bookId, "quantity", 1));
        assertThat(get("/api/orders/" + queueId + "/stream", null).statusCode()).isEqualTo(401);
        // Accept: text/event-stream, like a real SSE client: the error must still come back as JSON.
        HttpResponse<String> foreign = client.send(HttpRequest.newBuilder(uri("/api/orders/" + queueId + "/stream"))
                .header("Authorization", "Bearer " + otherToken)
                .header("Accept", "text/event-stream").build(), HttpResponse.BodyHandlers.ofString());
        assertThat(foreign.statusCode()).isEqualTo(404);
        assertThat(mapper.readTree(foreign.body()).path("message").asText()).isEqualTo("排队订单不存在");
        assertThat(foreign.headers().firstValue("Content-Type")).hasValueSatisfying(type -> assertThat(type).contains("json"));
        assertThat(get("/api/orders/does-not-exist", buyerToken).statusCode()).isEqualTo(404);
        readStream(queueId, buyerToken);
    }

    private String submit(Map<String, Object> body) throws Exception {
        HttpResponse<String> response = post("/api/orders", body, buyerToken);
        assertThat(response.statusCode()).isEqualTo(202);
        return mapper.readTree(response.body()).path("data").path("queueId").asText();
    }

    /** Reads the SSE stream until the server completes it after the final status. */
    private List<SseEvent> readStream(String queueId, String token) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(uri("/api/orders/" + queueId + "/stream"))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "text/event-stream").build();
        CompletableFuture<List<SseEvent>> events = client.sendAsync(request, HttpResponse.BodyHandlers.ofLines())
                .thenApply(response -> {
                    assertThat(response.statusCode()).isEqualTo(200);
                    assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                            type -> assertThat(type).startsWith("text/event-stream"));
                    List<SseEvent> parsed = new ArrayList<>();
                    String[] name = {null};
                    response.body().forEach(line -> {
                        if (line.startsWith("event:")) {
                            name[0] = line.substring(6).trim();
                        } else if (line.startsWith("data:")) {
                            parsed.add(new SseEvent(name[0], readJson(line.substring(5))));
                        }
                    });
                    return parsed;
                });
        return events.get(20, TimeUnit.SECONDS);
    }

    private JsonNode readJson(String json) {
        try {
            return mapper.readTree(json);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private User saveUser(String username) {
        User user = new User();
        user.setUsername(username);
        user.setPassword("123456");
        user.setRole("CUSTOMER");
        user.setEnabled(true);
        return users.save(user);
    }

    private Long saveBook(String title, int stock) {
        Book book = new Book();
        book.setTitle(title);
        book.setAuthor("Test");
        book.setPrice(new BigDecimal("10.00"));
        book.setStock(stock);
        return books.save(book).getId();
    }

    private String login(String username) throws Exception {
        HttpResponse<String> response = post("/api/v1/users/login",
                Map.of("username", username, "password", "123456"), null);
        return mapper.readTree(response.body()).path("data").path("accessToken").asText();
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, Object body, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private record SseEvent(String name, JsonNode data) {
    }
}

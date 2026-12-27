package org.sjtu.se.bookstore.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.sjtu.se.bookstore.entity.Book;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

/** Uses a REAL Redis, two independent clients, no Spring/MySQL/Seata mocks. */
@EnabledIfEnvironmentVariable(named = "RUN_REDIS_TESTS", matches = "true")
class BookDetailCacheIntegrationTest {
    static LettuceConnectionFactory first, second;
    static StringRedisTemplate redis;
    BookDetailCache cache, peer;
    long id;
    @BeforeAll static void connect() {
        int port = Integer.parseInt(System.getenv().getOrDefault("REDIS_PORT", "6388"));
        first = new LettuceConnectionFactory("127.0.0.1", port); first.afterPropertiesSet(); first.start();
        second = new LettuceConnectionFactory("127.0.0.1", port); second.afterPropertiesSet(); second.start();
        redis = new StringRedisTemplate(first);
    }
    @AfterAll static void disconnect() { first.destroy(); second.destroy(); }
    @BeforeEach void setup() {
        id = 8_000_000_000L + ThreadLocalRandom.current().nextInt(1_000_000);
        cache = new BookDetailCache(redis, new ObjectMapper(), 60, 1, 15000, 2000);
        peer = new BookDetailCache(new StringRedisTemplate(second), new ObjectMapper(), 60, 1, 15000, 2000);
    }
    @AfterEach void cleanup() { cache.evict(id); }
    Book book(String title) { Book value = new Book(); value.setId(id); value.setTitle(title); return value; }

    @Test void cacheHitSkipsLoaderAndHasExpiry() {
        assertEquals("original", cache.get(id, () -> Optional.of(book("original"))).orElseThrow().getTitle());
        assertEquals("original", peer.get(id, () -> { fail("cache hit must not query inventory"); return null; }).orElseThrow().getTitle());
        assertTrue(redis.getExpire(BookDetailCache.key(id)) > 0);
    }
    @Test void negativeCacheStopsPenetrationThenExpires() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        for (int i = 0; i < 10; i++) assertTrue(cache.get(id, () -> { calls.incrementAndGet(); return Optional.empty(); }).isEmpty());
        assertEquals(1, calls.get());
        assertEquals("null", redis.opsForValue().get(BookDetailCache.key(id)));
        Thread.sleep(1100);
        assertTrue(peer.get(id, () -> Optional.of(book("created"))).isPresent());
    }
    @Test void thirtyConcurrentMissesAcrossClientsLoadOnce() throws Exception {
        AtomicInteger calls = new AtomicInteger(); CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var futures = new ArrayList<Future<Optional<Book>>>();
            for (int i = 0; i < 30; i++) {
                BookDetailCache client = i % 2 == 0 ? cache : peer;
                futures.add(pool.submit(() -> { start.await(); return client.get(id, () -> {
                    calls.incrementAndGet();
                    try { Thread.sleep(150); } catch (InterruptedException e) { throw new RuntimeException(e); }
                    return Optional.of(book("shared"));
                }); }));
            }
            start.countDown();
            for (var future : futures) assertEquals("shared", future.get(5, TimeUnit.SECONDS).orElseThrow().getTitle());
        }
        assertEquals(1, calls.get());
        assertNull(redis.opsForValue().get(BookDetailCache.key(id) + ":lock"));
    }
    @Test void concurrentWriteFencesObsoleteRebuild() throws Exception {
        CountDownLatch reading = new CountDownLatch(1), written = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var pending = pool.submit(() -> cache.get(id, () -> {
                if (calls.incrementAndGet() == 1) {
                    reading.countDown();
                    try { assertTrue(written.await(3, TimeUnit.SECONDS)); } catch (InterruptedException e) { throw new RuntimeException(e); }
                    return Optional.of(book("obsolete"));
                }
                return Optional.of(book("updated"));
            }));
            assertTrue(reading.await(3, TimeUnit.SECONDS));
            peer.evict(id); written.countDown();
            assertEquals("updated", pending.get(5, TimeUnit.SECONDS).orElseThrow().getTitle());
        }
        assertEquals(2, calls.get());
    }
    @Test void loaderFailureDoesNotCreateNegativeCacheAndReleasesLock() {
        assertThrows(IllegalStateException.class, () -> cache.get(id, () -> { throw new IllegalStateException("RPC failure"); }));
        assertNull(redis.opsForValue().get(BookDetailCache.key(id)));
        assertNull(redis.opsForValue().get(BookDetailCache.key(id) + ":lock"));
    }
    @Test void timedOutWaiterDoesNotQueryDatabaseOrUnlockAnotherOwner() {
        String lock = BookDetailCache.key(id) + ":lock";
        redis.opsForValue().set(lock, "other-owner", Duration.ofSeconds(5));
        var impatient = new BookDetailCache(redis, new ObjectMapper(), 60, 15, 15000, 75);
        assertThrows(CacheUnavailableException.class, () -> impatient.get(id, () -> { fail("no fallback allowed"); return null; }));
        assertEquals("other-owner", redis.opsForValue().get(lock));
    }
}

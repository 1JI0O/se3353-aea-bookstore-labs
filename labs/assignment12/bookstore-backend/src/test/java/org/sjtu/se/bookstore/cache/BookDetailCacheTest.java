package org.sjtu.se.bookstore.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.sjtu.se.bookstore.entity.Book;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class BookDetailCacheTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void missLoadsFromDatabaseAndSubsequentHitReadsFromRedisAndEvictClearsKey() {
        InMemoryStringRedisTemplate redis = new InMemoryStringRedisTemplate();
        BookDetailCache cache = new BookDetailCache(redis, mapper, true, 120, 15, 5000, 1000);

        Book sample = new Book();
        sample.setId(4L);
        sample.setTitle("三体");
        sample.setAuthor("刘慈欣");
        sample.setPrice(new BigDecimal("49.00"));
        sample.setStock(88);

        AtomicInteger dbCalls = new AtomicInteger();

        // 1. First read misses Redis, loads from DB, and populates Redis.
        BookDetailCache.LookupResult first = cache.get(4L, () -> {
            dbCalls.incrementAndGet();
            return Optional.of(sample);
        });
        assertThat(first.cacheStatus()).isEqualTo("MISS");
        assertThat(first.book()).isPresent();
        assertThat(first.book().get().getTitle()).isEqualTo("三体");
        assertThat(dbCalls.get()).isEqualTo(1);
        assertThat(redis.store).containsKey(BookDetailCache.key(4L));

        // 2. Second read hits Redis without querying DB again.
        BookDetailCache.LookupResult second = cache.get(4L, () -> {
            dbCalls.incrementAndGet();
            return Optional.of(sample);
        });
        assertThat(second.cacheStatus()).isEqualTo("HIT");
        assertThat(second.book()).isPresent();
        assertThat(second.book().get().getTitle()).isEqualTo("三体");
        assertThat(dbCalls.get()).isEqualTo(1);
        assertThat(cache.stats()).containsEntry("loads", 1L).containsEntry("hits", 1L);

        // 3. Write invalidation evicts the cached entry.
        cache.evictAfterWrite(4L);
        assertThat(redis.store).doesNotContainKey(BookDetailCache.key(4L));
        assertThat(cache.stats()).containsEntry("evictions", 1L);
    }

    @Test
    void missingBookCachesNullPlaceholderToPreventCachePenetration() {
        InMemoryStringRedisTemplate redis = new InMemoryStringRedisTemplate();
        BookDetailCache cache = new BookDetailCache(redis, mapper, true, 120, 15, 5000, 1000);
        AtomicInteger dbCalls = new AtomicInteger();

        BookDetailCache.LookupResult first = cache.get(999L, () -> {
            dbCalls.incrementAndGet();
            return Optional.empty();
        });
        BookDetailCache.LookupResult second = cache.get(999L, () -> {
            dbCalls.incrementAndGet();
            return Optional.empty();
        });

        assertThat(first.cacheStatus()).isEqualTo("MISS");
        assertThat(first.book()).isEmpty();
        assertThat(second.cacheStatus()).isEqualTo("HIT");
        assertThat(second.book()).isEmpty();
        assertThat(dbCalls.get()).isEqualTo(1);
        assertThat(cache.stats()).containsEntry("nullHits", 1L);
    }

    @Test
    void bypassModeCallsLoaderDirectlyWithoutTouchingRedis() {
        InMemoryStringRedisTemplate redis = new InMemoryStringRedisTemplate();
        BookDetailCache cache = new BookDetailCache(redis, mapper, false, 120, 15, 5000, 1000);

        Book sample = new Book();
        sample.setId(1L);
        sample.setTitle("深入理解计算机系统");

        BookDetailCache.LookupResult result = cache.get(1L, () -> Optional.of(sample));
        assertThat(result.cacheStatus()).isEqualTo("BYPASS");
        assertThat(result.book()).isPresent();
        assertThat(redis.store).isEmpty();
    }

    /** Lightweight in-memory StringRedisTemplate double supporting the Cache-Aside operations. */
    static class InMemoryStringRedisTemplate extends StringRedisTemplate {
        final Map<String, String> store = new ConcurrentHashMap<>();

        @Override
        @SuppressWarnings("unchecked")
        public ValueOperations<String, String> opsForValue() {
            return (ValueOperations<String, String>) Proxy.newProxyInstance(
                    ValueOperations.class.getClassLoader(),
                    new Class<?>[]{ValueOperations.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "get" -> store.get(args[0]);
                        case "setIfAbsent" -> store.putIfAbsent((String) args[0], (String) args[1]) == null;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T execute(RedisScript<T> script, List<String> keys, Object... args) {
            if (keys.size() == 2 && args.length >= 2) {
                String dataKey = keys.get(0);
                String lockKey = keys.get(1);
                if (args[0].equals(store.get(lockKey))) {
                    store.put(dataKey, (String) args[1]);
                    return (T) Long.valueOf(1L);
                }
                return (T) Long.valueOf(0L);
            }
            if (keys.size() == 1 && args.length == 1) {
                String lockKey = keys.get(0);
                if (args[0].equals(store.get(lockKey))) {
                    store.remove(lockKey);
                    return (T) Long.valueOf(1L);
                }
                return (T) Long.valueOf(0L);
            }
            throw new UnsupportedOperationException("Unexpected script invocation");
        }

        @Override
        public Long delete(Collection<String> keys) {
            long removed = 0;
            for (String key : keys) {
                if (store.remove(key) != null) {
                    removed++;
                }
            }
            return removed;
        }
    }
}

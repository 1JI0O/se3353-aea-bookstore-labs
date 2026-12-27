package org.sjtu.se.bookstore.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.sjtu.se.bookstore.entity.Book;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;

/**
 * 图书详情 Redis Cache-Aside 缓存服务。
 * <ul>
 *   <li>读：先查 Redis，命中返回 {@code HIT}；未命中时使用互斥锁回源 MySQL 并回填 Redis，返回 {@code MISS}。</li>
 *   <li>写：更新或删除数据库后调用 {@link #evictAfterWrite(long)} 主动失效缓存，保证读写一致性。</li>
 *   <li>防穿透：不存在的图书写入短 TTL 占位值 {@code "null"}。</li>
 *   <li>防雪崩：在基础 TTL 上叠加随机抖动（0~20 秒）。</li>
 * </ul>
 */
@Service
public class BookDetailCache {

    public static final String PREFIX = "a12:book:";
    static final String NULL_VALUE = "null";
    private static final long RETRY_INTERVAL_MS = 25;
    private static final Logger log = LoggerFactory.getLogger(BookDetailCache.class);

    public record LookupResult(Optional<Book> book, String cacheStatus) {
    }

    private static final DefaultRedisScript<Long> PUBLISH_IF_OWNER = new DefaultRedisScript<>("""
        if redis.call('get', KEYS[2]) == ARGV[1] then
          redis.call('psetex', KEYS[1], ARGV[3], ARGV[2])
          return 1
        end
        return 0
        """, Long.class);

    private static final DefaultRedisScript<Long> UNLOCK_IF_OWNER = new DefaultRedisScript<>("""
        if redis.call('get', KEYS[1]) == ARGV[1] then
          return redis.call('del', KEYS[1])
        end
        return 0
        """, Long.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final boolean enabled;
    private final long ttlSeconds;
    private final long nullTtlSeconds;
    private final long lockMs;
    private final long waitMs;
    private final LongAdder hits = new LongAdder();
    private final LongAdder nullHits = new LongAdder();
    private final LongAdder loads = new LongAdder();
    private final LongAdder lockWaits = new LongAdder();
    private final LongAdder evictions = new LongAdder();

    public BookDetailCache(StringRedisTemplate redis, ObjectMapper mapper,
                           @Value("${bookstore.cache.enabled:true}") boolean enabled,
                           @Value("${bookstore.cache.ttl-seconds:120}") long ttlSeconds,
                           @Value("${bookstore.cache.null-ttl-seconds:15}") long nullTtlSeconds,
                           @Value("${bookstore.cache.lock-ms:15000}") long lockMs,
                           @Value("${bookstore.cache.wait-ms:2000}") long waitMs) {
        if (ttlSeconds < 1 || nullTtlSeconds < 1 || lockMs < 1 || waitMs < 1) {
            throw new IllegalArgumentException("Cache TTL and timeout must be positive");
        }
        this.redis = redis;
        this.mapper = mapper;
        this.enabled = enabled;
        this.ttlSeconds = ttlSeconds;
        this.nullTtlSeconds = nullTtlSeconds;
        this.lockMs = lockMs;
        this.waitMs = waitMs;
    }

    public static String key(long id) {
        return PREFIX + "{" + id + "}";
    }

    static String lockKey(long id) {
        return key(id) + ":lock";
    }

    public boolean isEnabled() {
        return enabled;
    }

    public LookupResult get(long id, Supplier<Optional<Book>> loader) {
        if (id < 1) {
            throw new IllegalArgumentException("图书 ID 必须为正整数");
        }
        if (!enabled) {
            return new LookupResult(loader.get(), "BYPASS");
        }
        String key = key(id);
        String lock = lockKey(id);
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(waitMs);
        try {
            do {
                String cached = redis.opsForValue().get(key);
                if (cached != null) {
                    return new LookupResult(decode(cached), "HIT");
                }
                String owner = UUID.randomUUID().toString();
                if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(lock, owner, Duration.ofMillis(lockMs)))) {
                    try {
                        cached = redis.opsForValue().get(key);
                        if (cached != null) {
                            return new LookupResult(decode(cached), "HIT");
                        }
                        Optional<Book> value = loadAndPublish(id, key, lock, owner, loader);
                        if (value != null) {
                            return new LookupResult(value, "MISS");
                        }
                    } finally {
                        redis.execute(UNLOCK_IF_OWNER, List.of(lock), owner);
                    }
                }
                lockWaits.increment();
                Thread.sleep(RETRY_INTERVAL_MS);
            } while (System.nanoTime() < deadline);
            throw new CacheUnavailableException("缓存正在重建，请稍后重试");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new CacheUnavailableException("缓存请求已中断", exception);
        } catch (DataAccessException | JsonProcessingException exception) {
            log.warn("CACHE_UNAVAILABLE bookId={} reason={}", id, exception.getMessage());
            throw new CacheUnavailableException("Redis 缓存服务暂不可用，请稍后重试", exception);
        }
    }

    private Optional<Book> loadAndPublish(long id, String key, String lock, String owner,
                                          Supplier<Optional<Book>> loader) throws JsonProcessingException {
        loads.increment();
        Optional<Book> value = loader.get();
        String json;
        long ttl;
        if (value.isPresent()) {
            json = mapper.writeValueAsString(value.get());
            ttl = ttlSeconds + ThreadLocalRandom.current().nextLong(21);
        } else {
            json = NULL_VALUE;
            ttl = nullTtlSeconds;
        }
        Long published = redis.execute(PUBLISH_IF_OWNER, List.of(key, lock), owner, json, Long.toString(ttl * 1000));
        if (!Long.valueOf(1).equals(published)) {
            return null;
        }
        log.info("CACHE_LOAD bookId={} missing={} ttl={}s", id, value.isEmpty(), ttl);
        return value;
    }

    private Optional<Book> decode(String json) throws JsonProcessingException {
        if (NULL_VALUE.equals(json)) {
            nullHits.increment();
            return Optional.empty();
        }
        Book book = mapper.readValue(json, Book.class);
        hits.increment();
        return Optional.of(book);
    }

    public void evict(long id) {
        if (!enabled) {
            return;
        }
        redis.delete(List.of(key(id), lockKey(id)));
        evictions.increment();
    }

    public void evictAfterWrite(long id) {
        if (!enabled) {
            return;
        }
        try {
            evict(id);
        } catch (DataAccessException exception) {
            log.error("CACHE_EVICTION_FAILED bookId={}; bounded by TTL", id, exception);
        }
    }

    public Map<String, Long> stats() {
        return Map.of(
                "hits", hits.sum(),
                "nullHits", nullHits.sum(),
                "loads", loads.sum(),
                "lockWaits", lockWaits.sum(),
                "evictions", evictions.sum()
        );
    }
}

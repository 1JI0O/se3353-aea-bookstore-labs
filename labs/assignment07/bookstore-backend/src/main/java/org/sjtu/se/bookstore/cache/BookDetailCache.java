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
 * 图书详情的 Redis Cache-Aside 缓存。
 * <ul>
 *   <li>读：先查 Redis，命中直接返回；未命中才回源（库存服务 → MySQL）并回填。</li>
 *   <li>写：调用方先写数据库，再调用 {@link #evict} 删除缓存，由下一次读重建。</li>
 *   <li>防穿透：不存在的图书缓存字符串 {@code "null"}，短 TTL。</li>
 *   <li>防击穿：缓存未命中时用 {@code SET lock token NX PX} 互斥，只有持锁线程查库重建，其余线程等待后重读缓存。</li>
 * </ul>
 * 仅用于详情展示；下单扣库存始终走库存服务的真实数据。
 */
@Service
public class BookDetailCache {
    public static final String PREFIX = "a7:book:";
    static final String NULL_VALUE = "null";
    private static final long RETRY_INTERVAL_MS = 25;
    private static final Logger log = LoggerFactory.getLogger(BookDetailCache.class);

    // 只有仍持有锁时才写入缓存。若重建期间发生写操作，evict 已删除锁，旧数据不会被写回。
    private static final DefaultRedisScript<Long> PUBLISH_IF_OWNER = new DefaultRedisScript<>("""
        if redis.call('get', KEYS[2]) == ARGV[1] then
          redis.call('psetex', KEYS[1], ARGV[3], ARGV[2])
          return 1
        end
        return 0
        """, Long.class);
    // 只释放自己的锁，避免锁过期后误删其他线程新加的锁。
    private static final DefaultRedisScript<Long> UNLOCK_IF_OWNER = new DefaultRedisScript<>("""
        if redis.call('get', KEYS[1]) == ARGV[1] then
          return redis.call('del', KEYS[1])
        end
        return 0
        """, Long.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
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
                           @Value("${bookstore.cache.ttl-seconds:60}") long ttlSeconds,
                           @Value("${bookstore.cache.null-ttl-seconds:15}") long nullTtlSeconds,
                           @Value("${bookstore.cache.lock-ms:15000}") long lockMs,
                           @Value("${bookstore.cache.wait-ms:2000}") long waitMs) {
        if (ttlSeconds < 1 || nullTtlSeconds < 1 || lockMs < 1 || waitMs < 1) {
            throw new IllegalArgumentException("Cache TTL and timeout must be positive");
        }
        this.redis = redis;
        this.mapper = mapper;
        this.ttlSeconds = ttlSeconds;
        this.nullTtlSeconds = nullTtlSeconds;
        this.lockMs = lockMs;
        this.waitMs = waitMs;
    }

    public static String key(long id) {
        // hash tag 让图书键和锁键落在同一个 slot，Lua 脚本可同时操作两者
        return PREFIX + "{" + id + "}";
    }

    static String lockKey(long id) {
        return key(id) + ":lock";
    }

    public Optional<Book> get(long id, Supplier<Optional<Book>> loader) {
        if (id < 1) {
            throw new IllegalArgumentException("图书 ID 必须为正整数");
        }
        String key = key(id);
        String lock = lockKey(id);
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(waitMs);
        try {
            do {
                // 1. 查缓存
                String cached = redis.opsForValue().get(key);
                if (cached != null) {
                    return decode(cached);
                }
                // 2. 未命中：抢重建锁（SET NX PX 是单条原子命令）
                String owner = UUID.randomUUID().toString();
                if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(lock, owner, Duration.ofMillis(lockMs)))) {
                    try {
                        // 双重检查：等待锁期间其他线程可能已完成重建
                        cached = redis.opsForValue().get(key);
                        if (cached != null) {
                            return decode(cached);
                        }
                        Optional<Book> value = loadAndPublish(id, key, lock, owner, loader);
                        if (value != null) {
                            return value;
                        }
                        // 返回 null：重建期间发生写操作，结果已过期，丢弃后重新读取
                    } finally {
                        redis.execute(UNLOCK_IF_OWNER, List.of(lock), owner);
                    }
                }
                // 3. 未抢到锁：短暂等待后重读缓存，不直接查库
                lockWaits.increment();
                Thread.sleep(RETRY_INTERVAL_MS);
            } while (System.nanoTime() < deadline);
            throw new CacheUnavailableException("缓存正在重建，请稍后重试");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new CacheUnavailableException("缓存请求已中断", exception);
        } catch (DataAccessException | JsonProcessingException exception) {
            // Redis 故障时返回 503，而不是让所有请求绕过缓存直接压到数据库
            throw new CacheUnavailableException("缓存服务暂不可用，请稍后重试", exception);
        }
    }

    /** 回源并回填缓存；若锁已被写操作撤销则返回 null，表示本次结果作废。 */
    private Optional<Book> loadAndPublish(long id, String key, String lock, String owner,
                                          Supplier<Optional<Book>> loader) throws JsonProcessingException {
        loads.increment();
        Optional<Book> value = loader.get();
        String json;
        long ttl;
        if (value.isPresent()) {
            json = mapper.writeValueAsString(value.get());
            // 随机 0-20 秒，避免大量 key 同时过期（缓存雪崩）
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

    /** 写数据库成功后调用：删除缓存，同时删除锁以作废正在进行的旧重建。 */
    public void evict(long id) {
        redis.delete(List.of(key(id), lockKey(id)));
        evictions.increment();
    }

    /** 删除缓存失败只记录日志，不把已提交的写操作报告为失败；旧值最多存活到 TTL 到期。 */
    public void evictAfterWrite(long id) {
        try {
            evict(id);
        } catch (DataAccessException exception) {
            log.error("CACHE_EVICTION_FAILED bookId={}; bounded by TTL", id, exception);
        }
    }

    public Map<String, Long> stats() {
        return Map.of("hits", hits.sum(), "nullHits", nullHits.sum(), "loads", loads.sum(),
                "lockWaits", lockWaits.sum(), "evictions", evictions.sum());
    }
}

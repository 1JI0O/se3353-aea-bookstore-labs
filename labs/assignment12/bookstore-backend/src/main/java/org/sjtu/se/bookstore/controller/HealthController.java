package org.sjtu.se.bookstore.controller;

import org.sjtu.se.bookstore.cache.BookDetailCache;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.InetAddress;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 容器化部署健康检查与内部依赖连通性探测接口。
 * 实时探测 MySQL（通过容器服务名 {@code mysql}）与 Redis（通过容器服务名 {@code redis}）的连接状态。
 */
@RestController
@RequestMapping({"/api/v1", "/api"})
public class HealthController {

    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate redisTemplate;
    private final BookDetailCache bookDetailCache;

    @Value("${spring.datasource.url}")
    private String datasourceUrl;

    @Value("${spring.data.redis.host:localhost}")
    private String redisHost;

    @Value("${spring.data.redis.port:6379}")
    private int redisPort;

    public HealthController(JdbcTemplate jdbcTemplate,
                            StringRedisTemplate redisTemplate,
                            BookDetailCache bookDetailCache) {
        this.jdbcTemplate = jdbcTemplate;
        this.redisTemplate = redisTemplate;
        this.bookDetailCache = bookDetailCache;
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> mysqlInfo = checkMySql();
        Map<String, Object> redisInfo = checkRedis();

        boolean mysqlUp = "UP".equals(mysqlInfo.get("status"));
        boolean redisUp = "UP".equals(redisInfo.get("status")) || "BYPASS".equals(redisInfo.get("status"));
        boolean overallUp = mysqlUp && redisUp;

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", overallUp ? "UP" : "DOWN");
        body.put("service", "bookstore-backend");
        body.put("timestamp", Instant.now().toString());
        body.put("containerHost", resolveHostName());
        body.put("javaVersion", Runtime.version().toString());
        body.put("mysql", mysqlInfo);
        body.put("redis", redisInfo);

        return ResponseEntity
                .status(overallUp ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE)
                .body(body);
    }

    private Map<String, Object> checkMySql() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("endpoint", sanitizeJdbcUrl(datasourceUrl));
        try {
            Integer ping = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            Long bookCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM books", Long.class);
            info.put("status", Integer.valueOf(1).equals(ping) ? "UP" : "DOWN");
            info.put("bookCount", bookCount);
        } catch (Exception exception) {
            info.put("status", "DOWN");
            info.put("error", exception.getMessage());
        }
        return info;
    }

    private Map<String, Object> checkRedis() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("endpoint", redisHost + ":" + redisPort);
        if (!bookDetailCache.isEnabled()) {
            info.put("status", "BYPASS");
            info.put("cacheStats", bookDetailCache.stats());
            return info;
        }
        try {
            String pong = redisTemplate.execute(RedisConnection::ping);
            info.put("status", "PONG".equalsIgnoreCase(pong) ? "UP" : "DOWN");
            info.put("ping", pong);
            info.put("cacheStats", bookDetailCache.stats());
        } catch (Exception exception) {
            info.put("status", "DOWN");
            info.put("error", exception.getMessage());
        }
        return info;
    }

    private String sanitizeJdbcUrl(String url) {
        if (url == null) {
            return "";
        }
        int queryStart = url.indexOf('?');
        return queryStart > 0 ? url.substring(0, queryStart) : url;
    }

    private String resolveHostName() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception ignored) {
            return "unknown";
        }
    }
}

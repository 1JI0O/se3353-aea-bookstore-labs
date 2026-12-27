package org.sjtu.se.bookstore.controller;

import org.neo4j.driver.exceptions.Neo4jException;
import org.sjtu.se.bookstore.dto.ApiResponse;
import org.sjtu.se.bookstore.dto.RecommendationOverviewResponse;
import org.sjtu.se.bookstore.dto.RecommendedBookResponse;
import org.sjtu.se.bookstore.security.JwtPrincipal;
import org.sjtu.se.bookstore.service.RecommendationService;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;

/**
 * 个性化图书推荐 REST 接口（基于 Neo4j 1~2 度好友多跳图查询）。
 * 同时支持 /api/recommend/* 与 /api/v1/recommend/* 路径。
 */
@RestController
@RequestMapping({"/api/recommend", "/api/v1/recommend"})
public class RecommendationController {

    private final RecommendationService recommendationService;

    public RecommendationController(RecommendationService recommendationService) {
        this.recommendationService = recommendationService;
    }

    /**
     * 获取推荐图书列表（1~2 度好友买过、当前用户尚未购买，按好友购买次数降序）。
     * 未传 username 时默认使用当前登录用户；普通用户仅可查询本人，管理员可指定任意 username 调试。
     */
    @GetMapping("/books")
    public List<RecommendedBookResponse> getRecommendedBooks(
            @RequestParam(required = false) String username,
            @RequestParam(defaultValue = "10") int limit,
            Principal principal) {
        String targetUsername = resolveTargetUsername(username, principal);
        return recommendationService.getRecommendedBooks(targetUsername, limit);
    }

    /**
     * 获取推荐总览：包含 1 度/2 度好友列表、当前用户已购过滤图书、推荐书单与 Cypher 查询语句。
     */
    @GetMapping("/overview")
    public RecommendationOverviewResponse getRecommendationOverview(
            @RequestParam(required = false) String username,
            @RequestParam(defaultValue = "10") int limit,
            Principal principal) {
        String targetUsername = resolveTargetUsername(username, principal);
        return recommendationService.getRecommendationOverview(targetUsername, limit);
    }

    private String resolveTargetUsername(String requestedUsername, Principal principal) {
        if (!(principal instanceof JwtPrincipal identity)) {
            throw new IllegalArgumentException("未获取到当前登录用户身份");
        }
        if (requestedUsername == null || requestedUsername.isBlank()) {
            return identity.username();
        }
        String trimmed = requestedUsername.trim();
        if (!trimmed.equals(identity.username()) && !"ADMIN".equals(identity.role())) {
            throw new ForbiddenRecommendationQueryException("只能查询当前登录用户的推荐列表");
        }
        return trimmed;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> handleIllegalArgument(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.fail(exception.getMessage()));
    }

    @ExceptionHandler(ForbiddenRecommendationQueryException.class)
    public ResponseEntity<ApiResponse<Void>> handleForbidden(ForbiddenRecommendationQueryException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiResponse.fail(exception.getMessage()));
    }

    @ExceptionHandler({DataAccessException.class, Neo4jException.class})
    public ResponseEntity<ApiResponse<Void>> handleGraphUnavailable(RuntimeException exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ApiResponse.fail("Neo4j 图数据库暂时不可用：" + exception.getMessage()));
    }

    private static final class ForbiddenRecommendationQueryException extends RuntimeException {
        ForbiddenRecommendationQueryException(String message) {
            super(message);
        }
    }
}

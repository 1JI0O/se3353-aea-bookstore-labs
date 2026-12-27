package org.sjtu.se.bookstore.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.sjtu.se.bookstore.dto.ApiResponse;
import org.sjtu.se.bookstore.dto.BookReviewStats;
import org.sjtu.se.bookstore.dto.ReplyRequest;
import org.sjtu.se.bookstore.dto.ReviewPipelineResponse;
import org.sjtu.se.bookstore.dto.ReviewRequest;
import org.sjtu.se.bookstore.dto.ReviewResponse;
import org.sjtu.se.bookstore.security.JwtPrincipal;
import org.sjtu.se.bookstore.service.ForbiddenOperationException;
import org.sjtu.se.bookstore.service.ReviewService;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.NoSuchElementException;

/** Book reviews (MongoDB). Every endpoint needs a JWT; deleting is limited to the author or an admin. */
@RestController
@RequestMapping("/api/v1")
public class ReviewController {

    private final ReviewService reviewService;

    public ReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping("/books/{bookId}/reviews")
    public List<ReviewResponse> listReviews(@PathVariable Long bookId) {
        return reviewService.listReviews(bookId);
    }

    /** Result of the aggregation pipeline: average rating and total number of replies. */
    @GetMapping("/books/{bookId}/reviews/stats")
    public BookReviewStats getStats(@PathVariable Long bookId) {
        return reviewService.getStats(bookId);
    }

    @PostMapping("/books/{bookId}/reviews")
    public ResponseEntity<ReviewResponse> createReview(@PathVariable Long bookId, @RequestBody ReviewRequest request,
                                                       HttpServletRequest http) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(reviewService.createReview(bookId, currentUser(http), request));
    }

    @PostMapping("/reviews/{reviewId}/replies")
    public ResponseEntity<ReviewResponse> addReply(@PathVariable String reviewId, @RequestBody ReplyRequest request,
                                                   HttpServletRequest http) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(reviewService.addReply(reviewId, currentUser(http), request));
    }

    @DeleteMapping("/reviews/{reviewId}")
    public ApiResponse<Void> deleteReview(@PathVariable String reviewId, HttpServletRequest http) {
        reviewService.deleteReview(reviewId, currentUser(http));
        return ApiResponse.ok("评论已删除", null);
    }

    @DeleteMapping("/reviews/{reviewId}/replies/{replyId}")
    public ReviewResponse deleteReply(@PathVariable String reviewId, @PathVariable String replyId,
                                      HttpServletRequest http) {
        return reviewService.deleteReply(reviewId, replyId, currentUser(http));
    }

    /** Admin: the pipeline stages as sent to MongoDB, the raw result, timing and the explain() summary. */
    @GetMapping("/admin/reviews/pipeline")
    public ReviewPipelineResponse runPipeline(@RequestParam Long bookId) {
        return reviewService.runPipeline(bookId);
    }

    private static JwtPrincipal currentUser(HttpServletRequest http) {
        return (JwtPrincipal) http.getUserPrincipal();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> handleBadRequest(IllegalArgumentException exception) {
        return error(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotFound(NoSuchElementException exception) {
        return error(HttpStatus.NOT_FOUND, exception.getMessage());
    }

    @ExceptionHandler(ForbiddenOperationException.class)
    public ResponseEntity<ApiResponse<Void>> handleForbidden(ForbiddenOperationException exception) {
        return error(HttpStatus.FORBIDDEN, exception.getMessage());
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ApiResponse<Void>> handleConflict(IllegalStateException exception) {
        return error(HttpStatus.CONFLICT, exception.getMessage());
    }

    @ExceptionHandler(DataAccessResourceFailureException.class)
    public ResponseEntity<ApiResponse<Void>> handleMongoDown(DataAccessResourceFailureException exception) {
        return error(HttpStatus.SERVICE_UNAVAILABLE, "评论服务暂不可用：无法连接 MongoDB");
    }

    private static ResponseEntity<ApiResponse<Void>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(ApiResponse.fail(message));
    }
}

package org.sjtu.se.bookstore.service;

import org.sjtu.se.bookstore.dto.BookReviewStats;
import org.sjtu.se.bookstore.dto.ReplyRequest;
import org.sjtu.se.bookstore.dto.ReviewPipelineResponse;
import org.sjtu.se.bookstore.dto.ReviewRequest;
import org.sjtu.se.bookstore.dto.ReviewResponse;
import org.sjtu.se.bookstore.security.JwtPrincipal;

import java.util.List;

/** Book reviews with nested replies, stored in MongoDB. */
public interface ReviewService {

    List<ReviewResponse> listReviews(Long bookId);

    /** Runs the $match / $unwind / $group pipeline for one book. */
    BookReviewStats getStats(Long bookId);

    /** Same pipeline, plus the rendered stages, raw result, timing and explain() summary. */
    ReviewPipelineResponse runPipeline(Long bookId);

    ReviewResponse createReview(Long bookId, JwtPrincipal user, ReviewRequest request);

    ReviewResponse addReply(String reviewId, JwtPrincipal user, ReplyRequest request);

    void deleteReview(String reviewId, JwtPrincipal user);

    ReviewResponse deleteReply(String reviewId, String replyId, JwtPrincipal user);

    /** Keeps the bookTitle copy in reviews in step after an admin renames a book. */
    void syncBookTitle(Long bookId, String title);

    /** Removes the reviews of a book that has been deleted from MySQL. */
    void deleteReviewsOfBook(Long bookId);
}

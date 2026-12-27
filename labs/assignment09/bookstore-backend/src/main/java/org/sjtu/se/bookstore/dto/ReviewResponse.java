package org.sjtu.se.bookstore.dto;

import org.sjtu.se.bookstore.document.Review;
import org.sjtu.se.bookstore.document.ReviewReply;
import org.sjtu.se.bookstore.document.UserRef;

import java.time.Instant;
import java.util.List;

/** A review with its nested replies, in the same shape as the MongoDB document (ObjectIds as hex strings). */
public record ReviewResponse(String id, Long bookId, String bookTitle, UserRef reviewer, Integer rating,
                             String content, Instant createdAt, List<Reply> replies) {

    public record Reply(String replyId, UserRef replier, String replyTo, String content, Instant createdAt) {
        static Reply from(ReviewReply reply) {
            return new Reply(reply.replyId().toHexString(), reply.replier(), reply.replyTo(),
                    reply.content(), reply.createdAt());
        }
    }

    public static ReviewResponse from(Review review) {
        return new ReviewResponse(review.getId(), review.getBookId(), review.getBookTitle(), review.getReviewer(),
                review.getRating(), review.getContent(), review.getCreatedAt(),
                review.getReplies().stream().map(Reply::from).toList());
    }
}

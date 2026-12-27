package org.sjtu.se.bookstore.dto;

/**
 * POST /api/v1/reviews/{reviewId}/replies body: {"content":"...","replyTo":"alice"}.
 * replyTo is optional: omitted for a reply to the review itself, or the username of the reviewer /
 * an earlier replier in the same thread.
 */
public record ReplyRequest(String content, String replyTo) {
}

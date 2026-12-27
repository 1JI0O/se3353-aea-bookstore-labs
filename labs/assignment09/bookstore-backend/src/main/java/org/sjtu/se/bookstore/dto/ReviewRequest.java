package org.sjtu.se.bookstore.dto;

/** POST /api/v1/books/{bookId}/reviews body: {"rating":5,"content":"..."}. */
public record ReviewRequest(Integer rating, String content) {
}

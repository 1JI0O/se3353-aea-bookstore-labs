package org.sjtu.se.bookstore.dto;

/**
 * Output of the aggregation pipeline for one book.
 *
 * @param averageRating rounded to two decimals; null when the book has no reviews yet
 * @param totalReplies  number of elements in all replies arrays of the book's reviews
 */
public record BookReviewStats(Long bookId, long reviewCount, Double averageRating, long totalReplies) {

    public static BookReviewStats empty(Long bookId) {
        return new BookReviewStats(bookId, 0, null, 0);
    }
}

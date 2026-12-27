package org.sjtu.se.bookstore.vector;

public record VectorSearchHit(
        long bookId,
        String title,
        String author,
        String category,
        double price,
        double score
) {
}

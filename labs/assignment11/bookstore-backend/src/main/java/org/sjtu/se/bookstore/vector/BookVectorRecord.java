package org.sjtu.se.bookstore.vector;

public record BookVectorRecord(
        long bookId,
        String title,
        String author,
        String category,
        double price,
        float[] embedding
) {
}

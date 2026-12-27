package org.sjtu.se.bookstore.dto;

import java.math.BigDecimal;

public record SemanticSearchItemResponse(
        Long id,
        String title,
        String author,
        String isbn,
        BigDecimal price,
        String cover,
        String category,
        String publisher,
        Integer stock,
        String description,
        double score,
        double matchPercent,
        boolean literalMatch
) {
}

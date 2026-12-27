package org.sjtu.se.bookstore.dto;

import java.math.BigDecimal;
import java.util.List;

public record SemanticSearchResponse(
        String query,
        int topK,
        String category,
        BigDecimal minPrice,
        BigDecimal maxPrice,
        String filterExpression,
        String embeddingProvider,
        String embeddingModel,
        int embeddingDimension,
        String collectionName,
        String indexType,
        String metricType,
        long latencyMs,
        int totalHits,
        List<SemanticSearchItemResponse> items
) {
}

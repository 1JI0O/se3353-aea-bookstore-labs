package org.sjtu.se.bookstore.dto;

import java.util.List;

public record VectorCollectionStatus(
        boolean available,
        String collectionName,
        boolean collectionExists,
        boolean loaded,
        String indexType,
        String metricType,
        String embeddingProvider,
        String embeddingModel,
        int embeddingDimension,
        long entityCount,
        List<String> categories
) {
    public VectorCollectionStatus withCategories(List<String> categories) {
        return new VectorCollectionStatus(
                available,
                collectionName,
                collectionExists,
                loaded,
                indexType,
                metricType,
                embeddingProvider,
                embeddingModel,
                embeddingDimension,
                entityCount,
                categories
        );
    }
}

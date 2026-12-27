package org.sjtu.se.bookstore.dto;

public record VectorSyncResponse(
        String collectionName,
        String embeddingModel,
        int embeddingDimension,
        int syncedCount,
        long latencyMs
) {
}

package org.sjtu.se.bookstore.dto;

import org.bson.Document;

import java.util.List;

/**
 * Admin view of one pipeline run: the stages exactly as sent to MongoDB, the raw result documents,
 * and what explain() reports for the $match stage.
 */
public record ReviewPipelineResponse(Long bookId, List<Document> pipeline, List<Document> result,
                                     BookReviewStats stats, double elapsedMs, PlanSummary plan) {

    /** winningPlan stages (e.g. FETCH, IXSCAN), the index used, and keys/documents examined. */
    public record PlanSummary(List<String> stages, String indexName, Long keysExamined, Long docsExamined,
                              long documentsInCollection) {
    }
}

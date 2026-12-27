package org.sjtu.se.bookstore.dto;

import com.fasterxml.jackson.databind.JsonNode;

public record ToolExecutionTrace(
        int round,
        String thought,
        String callId,
        String functionName,
        JsonNode arguments,
        JsonNode result,
        String status
) {
}

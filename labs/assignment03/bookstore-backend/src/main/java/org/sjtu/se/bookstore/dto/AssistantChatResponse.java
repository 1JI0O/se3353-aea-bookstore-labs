package org.sjtu.se.bookstore.dto;

import java.util.List;

public record AssistantChatResponse(String reply, String model, List<ToolExecutionTrace> toolCalls) {
}

package org.sjtu.se.bookstore.dto;

import java.util.List;

public record AssistantChatRequest(String message, List<AssistantHistoryMessage> history) {
}

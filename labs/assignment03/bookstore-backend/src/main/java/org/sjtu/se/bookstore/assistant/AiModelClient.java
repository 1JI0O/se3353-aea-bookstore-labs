package org.sjtu.se.bookstore.assistant;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

public interface AiModelClient {

    JsonNode complete(List<JsonNode> messages, JsonNode tools);

    default JsonNode complete(List<JsonNode> messages, JsonNode tools, boolean requireTool) {
        return complete(messages, tools);
    }

    String modelName();
}

package org.sjtu.se.bookstore.assistant;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

public interface AiModelClient {

    JsonNode complete(List<JsonNode> messages, JsonNode tools);

    String modelName();
}

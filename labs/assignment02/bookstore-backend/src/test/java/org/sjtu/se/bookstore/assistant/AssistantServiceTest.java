package org.sjtu.se.bookstore.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.sjtu.se.bookstore.dto.AssistantChatRequest;
import org.sjtu.se.bookstore.dto.AssistantChatResponse;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.repository.BookRepository;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AssistantServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void parsesToolCallExecutesFunctionAndReturnsResultToModel() throws Exception {
        StubModelClient modelClient = new StubModelClient();
        BookRepository bookRepository = mock(BookRepository.class);
        Book book = new Book();
        book.setTitle("三体");
        book.setStock(88);
        when(bookRepository.findByIsbn("9787536692930")).thenReturn(java.util.Optional.of(book));
        BookstoreToolService toolService = new BookstoreToolService(bookRepository, objectMapper);
        ToolSchemas schemas = new ToolSchemas(objectMapper);

        AssistantService service = new AssistantService(modelClient, toolService, schemas, objectMapper);
        AssistantChatResponse response = service.chat(new AssistantChatRequest("查一下三体库存", List.of()));

        assertThat(response.reply()).isEqualTo("《三体》当前库存 88 本。");
        assertThat(response.toolCalls()).hasSize(1);
        assertThat(response.toolCalls().get(0).functionName()).isEqualTo("check_inventory");
        assertThat(response.toolCalls().get(0).arguments().path("isbn").asText()).isEqualTo("9787536692930");
        assertThat(modelClient.capturedMessages).hasSize(2);
        List<JsonNode> secondRequest = modelClient.capturedMessages.get(1);
        JsonNode returnedToolMessage = secondRequest.get(secondRequest.size() - 1);
        assertThat(returnedToolMessage.path("role").asText()).isEqualTo("tool");
        assertThat(returnedToolMessage.path("tool_call_id").asText()).isEqualTo("call_inventory_1");
        assertThat(returnedToolMessage.path("content").asText()).contains("\"stock\":88");
    }

    private ObjectNode toolCallMessage() {
        ObjectNode function = objectMapper.createObjectNode();
        function.put("name", "check_inventory");
        function.put("arguments", "{\"isbn\":\"9787536692930\"}");

        ObjectNode toolCall = objectMapper.createObjectNode();
        toolCall.put("id", "call_inventory_1");
        toolCall.put("type", "function");
        toolCall.set("function", function);

        ObjectNode message = objectMapper.createObjectNode();
        message.put("role", "assistant");
        message.putNull("content");
        message.putArray("tool_calls").add(toolCall);
        return message;
    }

    private ObjectNode finalMessage() {
        ObjectNode message = objectMapper.createObjectNode();
        message.put("role", "assistant");
        message.put("content", "《三体》当前库存 88 本。");
        return message;
    }

    private class StubModelClient implements AiModelClient {

        private final List<List<JsonNode>> capturedMessages = new ArrayList<>();

        @Override
        public JsonNode complete(List<JsonNode> messages, JsonNode tools) {
            capturedMessages.add(messages.stream().map(node -> (JsonNode) node.deepCopy()).toList());
            return capturedMessages.size() == 1 ? toolCallMessage() : finalMessage();
        }

        @Override
        public String modelName() {
            return "deepseek-v4-flash";
        }
    }
}

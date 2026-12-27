package org.sjtu.se.bookstore.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.sjtu.se.bookstore.dto.AssistantChatRequest;
import org.sjtu.se.bookstore.dto.AssistantChatResponse;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.repository.BookRepository;
import org.springframework.core.io.ClassPathResource;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AssistantServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void mixedRequestSearchesBooksThenPolicyThenAnswersWithEvidence() throws Exception {
        StubModelClient modelClient = new StubModelClient();
        BookRepository repository = mock(BookRepository.class);
        Book book = new Book();
        book.setId(6L);
        book.setTitle("微服务设计");
        when(repository.findAllBooks()).thenReturn(List.of(book));
        GuideToolService toolService = new GuideToolService(repository,
                new PolicyIndex(new ClassPathResource("policy/store-policy.txt")), objectMapper);
        ToolSchemas schemas = new ToolSchemas(objectMapper);

        AssistantService service = new AssistantService(modelClient, toolService, schemas, objectMapper);
        AssistantChatResponse response = service.chat(new AssistantChatRequest(
                "我想买一本关于微服务的书，拆了塑封还能退吗？", List.of()));

        assertThat(response.reply()).contains("[P03]");
        assertThat(response.toolCalls()).extracting("functionName")
                .containsExactly("search_book_catalog", "query_store_policy");
        assertThat(response.toolCalls()).extracting("round").containsExactly(1, 2);
        assertThat(response.toolCalls()).allSatisfy(trace -> assertThat(trace.thought()).isNotBlank());
        assertThat(modelClient.capturedMessages).hasSize(3);
        assertThat(modelClient.allowedTools.get(0).get(0).path("function").path("name").asText())
                .isEqualTo("search_book_catalog");
        assertThat(modelClient.allowedTools.get(1).get(0).path("function").path("name").asText())
                .isEqualTo("query_store_policy");
        List<JsonNode> second = modelClient.capturedMessages.get(1);
        List<JsonNode> third = modelClient.capturedMessages.get(2);
        assertThat(second.get(second.size() - 1).path("content").asText()).contains("微服务设计");
        assertThat(third.get(third.size() - 1).path("content").asText()).contains("P03");
        assertThat(modelClient.required).containsExactly(true, true, false);
    }

    @Test
    void policyOnlyRequestDoesNotRequireCatalog() throws Exception {
        StubModelClient modelClient = new StubModelClient(true);
        GuideToolService toolService = new GuideToolService(mock(BookRepository.class),
                new PolicyIndex(new ClassPathResource("policy/store-policy.txt")), objectMapper);
        AssistantChatResponse answer = new AssistantService(modelClient, toolService,
                new ToolSchemas(objectMapper), objectMapper)
                .chat(new AssistantChatRequest("拆封后可以换货吗？", List.of()));
        assertThat(answer.toolCalls()).extracting("functionName").containsExactly("query_store_policy");
        assertThat(modelClient.allowedTools.get(0).get(0).path("function").path("name").asText())
                .isEqualTo("query_store_policy");
    }

    private ObjectNode toolCallMessage(String name, String id, String query) {
        ObjectNode function = objectMapper.createObjectNode();
        function.put("name", name);
        function.put("arguments", "{\"query\":\"" + query + "\"}");

        ObjectNode toolCall = objectMapper.createObjectNode();
        toolCall.put("id", id);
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
        message.put("content", "推荐《微服务设计》。拆封后不支持无理由退货 [P03]。");
        return message;
    }

    private class StubModelClient implements AiModelClient {

        private final List<List<JsonNode>> capturedMessages = new ArrayList<>();
        private final List<JsonNode> allowedTools = new ArrayList<>();
        private final List<Boolean> required = new ArrayList<>();
        private final boolean policyOnly;

        private StubModelClient() { this(false); }

        private StubModelClient(boolean policyOnly) { this.policyOnly = policyOnly; }

        @Override
        public JsonNode complete(List<JsonNode> messages, JsonNode tools) {
            return complete(messages, tools, false);
        }

        @Override
        public JsonNode complete(List<JsonNode> messages, JsonNode tools, boolean requireTool) {
            capturedMessages.add(messages.stream().map(node -> (JsonNode) node.deepCopy()).toList());
            allowedTools.add(tools.deepCopy());
            required.add(requireTool);
            if (policyOnly) {
                return capturedMessages.size() == 1
                        ? toolCallMessage("query_store_policy", "call_policy_1", "拆封后换货") : finalMessage();
            }
            return switch (capturedMessages.size()) {
                case 1 -> toolCallMessage("search_book_catalog", "call_book_1", "微服务");
                case 2 -> toolCallMessage("query_store_policy", "call_policy_2", "拆封塑封退货");
                default -> finalMessage();
            };
        }

        @Override
        public String modelName() {
            return "deepseek-v4-flash";
        }
    }
}

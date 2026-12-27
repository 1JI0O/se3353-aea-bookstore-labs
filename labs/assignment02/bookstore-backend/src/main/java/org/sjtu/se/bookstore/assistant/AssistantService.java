package org.sjtu.se.bookstore.assistant;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.sjtu.se.bookstore.dto.AssistantChatRequest;
import org.sjtu.se.bookstore.dto.AssistantChatResponse;
import org.sjtu.se.bookstore.dto.AssistantHistoryMessage;
import org.sjtu.se.bookstore.dto.ToolExecutionTrace;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Service
public class AssistantService {

    private static final int MAX_HISTORY_MESSAGES = 12;
    private static final int MAX_TOOL_ROUNDS = 4;
    private static final Set<String> ALLOWED_HISTORY_ROLES = Set.of("user", "assistant");
    private static final String SYSTEM_PROMPT = """
            你是电子书城客服 AI 助手。回答必须使用简洁、友好的中文纯文本，不使用 Markdown 标记。
            当用户询问实时库存时，必须调用 check_inventory；询问竞争对手价格时，必须调用 get_competitor_price。
            同一个问题需要两类数据时，应同时调用两个函数。绝不能编造库存或价格。
            工具返回 success=false 时，明确说明失败原因；若 ISBN 错误，主动请用户提供正确的 10 位或 13 位 ISBN；
            若接口超时，说明这是模拟超时并建议稍后重试。不得把工具错误伪装成成功结果。
            工具结果中的 competitor price 为模拟数据，应在回答中明确标注“模拟”。
            """;

    private final AiModelClient modelClient;
    private final BookstoreToolService toolService;
    private final ToolSchemas toolSchemas;
    private final ObjectMapper objectMapper;

    public AssistantService(
            AiModelClient modelClient,
            BookstoreToolService toolService,
            ToolSchemas toolSchemas,
            ObjectMapper objectMapper
    ) {
        this.modelClient = modelClient;
        this.toolService = toolService;
        this.toolSchemas = toolSchemas;
        this.objectMapper = objectMapper;
    }

    public AssistantChatResponse chat(AssistantChatRequest request) {
        if (request == null || !StringUtils.hasText(request.message())) {
            throw new IllegalArgumentException("消息不能为空");
        }
        if (request.message().trim().length() > 2_000) {
            throw new IllegalArgumentException("单条消息不能超过 2000 个字符");
        }

        List<JsonNode> messages = buildMessages(request);
        List<ToolExecutionTrace> traces = new ArrayList<>();

        for (int round = 0; round < MAX_TOOL_ROUNDS; round++) {
            JsonNode assistantMessage = modelClient.complete(messages, toolSchemas.get());
            messages.add(assistantMessage.deepCopy());
            JsonNode toolCalls = assistantMessage.path("tool_calls");

            if (!toolCalls.isArray() || toolCalls.isEmpty()) {
                String content = assistantMessage.path("content").asText("").trim();
                if (content.isBlank()) {
                    throw new AiProviderException("大模型未返回回答内容", false);
                }
                return new AssistantChatResponse(content, modelClient.modelName(), traces);
            }

            for (JsonNode toolCall : toolCalls) {
                handleToolCall(toolCall, messages, traces);
            }
        }

        throw new AiProviderException("工具调用轮次超过安全上限，已停止处理", false);
    }

    private List<JsonNode> buildMessages(AssistantChatRequest request) {
        List<JsonNode> messages = new ArrayList<>();
        messages.add(message("system", SYSTEM_PROMPT));

        List<AssistantHistoryMessage> history = request.history() == null ? List.of() : request.history();
        int start = Math.max(0, history.size() - MAX_HISTORY_MESSAGES);
        for (AssistantHistoryMessage item : history.subList(start, history.size())) {
            if (item == null || !ALLOWED_HISTORY_ROLES.contains(item.role()) || !StringUtils.hasText(item.content())) {
                continue;
            }
            messages.add(message(item.role(), item.content().trim()));
        }
        messages.add(message("user", request.message().trim()));
        return messages;
    }

    private void handleToolCall(
            JsonNode toolCall,
            List<JsonNode> messages,
            List<ToolExecutionTrace> traces
    ) {
        String callId = toolCall.path("id").asText("");
        String functionName = toolCall.path("function").path("name").asText("");
        String rawArguments = toolCall.path("function").path("arguments").asText("{}");

        JsonNode arguments;
        JsonNode result;
        try {
            arguments = objectMapper.readTree(rawArguments);
            result = toolService.execute(functionName, arguments);
        } catch (JsonProcessingException exception) {
            arguments = objectMapper.createObjectNode().put("raw", rawArguments);
            result = invalidJsonResult();
        } catch (RuntimeException exception) {
            result = internalToolError();
            arguments = safeArguments(rawArguments);
        }

        boolean success = result.path("success").asBoolean(false);
        traces.add(new ToolExecutionTrace(
                callId,
                functionName,
                arguments,
                result,
                success ? "success" : "error"
        ));

        ObjectNode toolMessage = objectMapper.createObjectNode();
        toolMessage.put("role", "tool");
        toolMessage.put("tool_call_id", callId);
        toolMessage.put("content", result.toString());
        messages.add(toolMessage);
    }

    private JsonNode safeArguments(String rawArguments) {
        try {
            return objectMapper.readTree(rawArguments);
        } catch (JsonProcessingException exception) {
            return objectMapper.createObjectNode().put("raw", rawArguments);
        }
    }

    private ObjectNode invalidJsonResult() {
        ObjectNode error = objectMapper.createObjectNode();
        error.put("success", false);
        error.put("errorCode", "MALFORMED_TOOL_ARGUMENTS");
        error.put("message", "模型生成的工具参数不是合法 JSON，请修正后重试");
        error.put("retryable", true);
        return error;
    }

    private ObjectNode internalToolError() {
        ObjectNode error = objectMapper.createObjectNode();
        error.put("success", false);
        error.put("errorCode", "TOOL_EXECUTION_ERROR");
        error.put("message", "本地函数执行失败");
        error.put("retryable", true);
        return error;
    }

    private ObjectNode message(String role, String content) {
        ObjectNode message = objectMapper.createObjectNode();
        message.put("role", role);
        message.put("content", content);
        return message;
    }
}

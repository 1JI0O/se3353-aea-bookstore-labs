package org.sjtu.se.bookstore.controller;

import com.fasterxml.jackson.databind.JsonNode;
import org.sjtu.se.bookstore.assistant.AiProviderException;
import org.sjtu.se.bookstore.assistant.AssistantService;
import org.sjtu.se.bookstore.assistant.PolicyIndex;
import org.sjtu.se.bookstore.assistant.ToolSchemas;
import org.sjtu.se.bookstore.dto.ApiResponse;
import org.sjtu.se.bookstore.dto.AssistantChatRequest;
import org.sjtu.se.bookstore.dto.AssistantChatResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/assistant")
public class AssistantController {

    private final AssistantService assistantService;
    private final ToolSchemas toolSchemas;
    private final PolicyIndex policyIndex;

    public AssistantController(AssistantService assistantService, ToolSchemas toolSchemas, PolicyIndex policyIndex) {
        this.assistantService = assistantService;
        this.toolSchemas = toolSchemas;
        this.policyIndex = policyIndex;
    }

    @PostMapping("/chat")
    public ApiResponse<AssistantChatResponse> chat(@RequestBody AssistantChatRequest request) {
        return ApiResponse.ok("AI 助手回答成功", assistantService.chat(request));
    }

    @GetMapping("/tools")
    public ApiResponse<JsonNode> tools() {
        return ApiResponse.ok("Function Schema 查询成功", toolSchemas.get());
    }

    @GetMapping("/policy/index")
    public ApiResponse<Map<String, Object>> policyIndex() {
        return ApiResponse.ok("政策索引已加载", Map.of(
                "source", "store-policy.txt",
                "embedding", "hashed-character-tfidf",
                "dimensions", policyIndex.dimensions(),
                "chunkCount", policyIndex.chunkCount(),
                "chunks", policyIndex.chunks()
        ));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> handleBadRequest(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(ApiResponse.fail(exception.getMessage()));
    }

    @ExceptionHandler(AiProviderException.class)
    public ResponseEntity<ApiResponse<Void>> handleAiError(AiProviderException exception) {
        HttpStatus status = exception.isTimeout() ? HttpStatus.GATEWAY_TIMEOUT : HttpStatus.BAD_GATEWAY;
        return ResponseEntity.status(status).body(ApiResponse.fail(exception.getMessage()));
    }
}

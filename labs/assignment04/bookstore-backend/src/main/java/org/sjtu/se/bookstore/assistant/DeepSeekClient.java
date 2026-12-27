package org.sjtu.se.bookstore.assistant;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;

@Component
public class DeepSeekClient implements AiModelClient {

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final URI endpoint;
    private final String apiKey;
    private final String model;
    private final Duration requestTimeout;

    public DeepSeekClient(
            ObjectMapper objectMapper,
            @Value("${assistant.ai.base-url}") String baseUrl,
            @Value("${assistant.ai.api-key:}") String configuredApiKey,
            @Value("${assistant.ai.api-key-file:}") String configuredApiKeyFile,
            @Value("${assistant.ai.model}") String model,
            @Value("${assistant.ai.connect-timeout-seconds:10}") long connectTimeoutSeconds,
            @Value("${assistant.ai.request-timeout-seconds:45}") long requestTimeoutSeconds
    ) {
        this.objectMapper = objectMapper;
        this.model = validateFlashModel(model);
        this.endpoint = chatCompletionsEndpoint(baseUrl);
        this.apiKey = resolveApiKey(configuredApiKey, configuredApiKeyFile);
        this.requestTimeout = Duration.ofSeconds(requestTimeoutSeconds);
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(connectTimeoutSeconds))
                .build();
    }

    @Override
    public JsonNode complete(List<JsonNode> messages, JsonNode tools) {
        return complete(messages, tools, false);
    }

    @Override
    public JsonNode complete(List<JsonNode> messages, JsonNode tools, boolean requireTool) {
        if (apiKey.isBlank()) {
            throw new AiProviderException(
                    "未配置 DeepSeek API Key。请设置 DEEPSEEK_API_KEY 或 DEEPSEEK_API_KEY_FILE。",
                    false
            );
        }

        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("model", model);
        payload.set("messages", toArray(messages));
        payload.set("tools", tools);
        // Flash thinking mode rejects tool_choice=required; the state graph enforces missing steps.
        payload.put("tool_choice", "auto");
        payload.put("temperature", 0.1);

        try {
            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(requestTimeout)
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = httpClient.send(
                    request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw providerHttpError(response.statusCode(), response.body());
            }

            JsonNode responseJson = objectMapper.readTree(response.body());
            JsonNode message = responseJson.path("choices").path(0).path("message");
            if (!message.isObject()) {
                throw new AiProviderException("大模型响应中缺少 choices[0].message", false);
            }
            return message;
        } catch (java.net.http.HttpTimeoutException exception) {
            throw new AiProviderException("大模型请求超时，请稍后重试", true, exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AiProviderException("大模型请求被中断", true, exception);
        } catch (IOException exception) {
            throw new AiProviderException("无法连接大模型服务：" + exception.getMessage(), true, exception);
        }
    }

    @Override
    public String modelName() {
        return model;
    }

    private ArrayNode toArray(List<JsonNode> messages) {
        ArrayNode array = objectMapper.createArrayNode();
        messages.forEach(array::add);
        return array;
    }

    private AiProviderException providerHttpError(int status, String body) {
        String detail = "";
        try {
            detail = objectMapper.readTree(body).path("error").path("message").asText("");
        } catch (JsonProcessingException ignored) {
            // Do not include a raw provider response because it may contain sensitive details.
        }
        String suffix = detail.isBlank() ? "" : "：" + detail;
        boolean retryable = status == 408 || status == 429 || status >= 500;
        return new AiProviderException("大模型服务返回 HTTP " + status + suffix, retryable);
    }

    private String validateFlashModel(String configuredModel) {
        String normalized = configuredModel == null ? "" : configuredModel.trim();
        if (normalized.isBlank()) {
            throw new IllegalArgumentException("必须配置 DeepSeek flash 模型");
        }
        String lower = normalized.toLowerCase(Locale.ROOT);
        if (lower.contains("pro") || !lower.contains("flash")) {
            throw new IllegalArgumentException("本作业只允许使用 flash 模型，当前配置为：" + normalized);
        }
        return normalized;
    }

    private URI chatCompletionsEndpoint(String baseUrl) {
        String normalized = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        if (normalized.isBlank()) {
            throw new IllegalArgumentException("DeepSeek Base URL 不能为空");
        }
        if (normalized.endsWith("/chat/completions")) {
            return URI.create(normalized);
        }
        return URI.create(normalized + "/chat/completions");
    }

    private String resolveApiKey(String configuredKey, String configuredFile) {
        if (configuredKey != null && !configuredKey.isBlank()) {
            return configuredKey.trim();
        }
        if (configuredFile != null && !configuredFile.isBlank()) {
            return readKeyFile(Path.of(configuredFile.trim()));
        }

        Path cursor = Path.of("").toAbsolutePath();
        for (int i = 0; i < 5 && cursor != null; i++) {
            Path candidate = cursor.resolve(".deepseek_key");
            if (Files.isRegularFile(candidate)) {
                return readKeyFile(candidate);
            }
            cursor = cursor.getParent();
        }
        return "";
    }

    private String readKeyFile(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8).trim();
        } catch (IOException exception) {
            throw new IllegalArgumentException("无法读取 DeepSeek API Key 文件：" + path, exception);
        }
    }
}

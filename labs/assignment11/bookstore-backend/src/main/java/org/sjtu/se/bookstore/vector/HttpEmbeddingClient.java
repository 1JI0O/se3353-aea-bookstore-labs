package org.sjtu.se.bookstore.vector;

import com.fasterxml.jackson.databind.JsonNode;
import org.sjtu.se.bookstore.config.EmbeddingProperties;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Real-time Embedding API client supporting both local Ollama (/api/embed) and
 * OpenAI-compatible Embedding APIs (/v1/embeddings, e.g. OpenAI / DashScope / SiliconFlow).
 */
@Component
public class HttpEmbeddingClient implements EmbeddingClient {

    private final EmbeddingProperties properties;
    private final RestClient restClient;

    public HttpEmbeddingClient(EmbeddingProperties properties) {
        this.properties = properties;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.min(properties.getTimeoutMs(), 10000));
        factory.setReadTimeout(properties.getTimeoutMs());
        this.restClient = RestClient.builder()
                .requestFactory(factory)
                .build();
    }

    @Override
    public float[] embed(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("查询或向量化文本不能为空");
        }
        List<float[]> results = embedBatch(List.of(text));
        if (results.isEmpty()) {
            throw new VectorSearchUnavailableException("Embedding 模型未返回任何向量数据");
        }
        return results.get(0);
    }

    @Override
    public List<float[]> embedBatch(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            return List.of();
        }
        String provider = properties.getProvider() == null ? "ollama" : properties.getProvider().trim().toLowerCase();
        try {
            if ("openai".equals(provider)) {
                return callOpenAiCompatible(texts);
            }
            return callOllama(texts);
        } catch (RestClientException exception) {
            throw new VectorSearchUnavailableException(
                    "调用 Embedding 服务失败 (" + provider + "/" + properties.getModel() + "): " + exception.getMessage(),
                    exception
            );
        }
    }

    private List<float[]> callOllama(List<String> texts) {
        String url = stripTrailingSlash(properties.getBaseUrl()) + "/api/embed";
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", properties.getModel());
        body.put("input", texts);

        JsonNode response = restClient.post()
                .uri(url)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(JsonNode.class);

        if (response == null || !response.has("embeddings") || !response.get("embeddings").isArray()) {
            throw new VectorSearchUnavailableException("Ollama /api/embed 响应格式异常，缺少 embeddings 字段");
        }
        List<float[]> vectors = new ArrayList<>();
        for (JsonNode vecNode : response.get("embeddings")) {
            vectors.add(toFloatArray(vecNode));
        }
        if (vectors.size() != texts.size()) {
            throw new VectorSearchUnavailableException("Ollama 返回向量数量与输入条数不一致");
        }
        return vectors;
    }

    private List<float[]> callOpenAiCompatible(List<String> texts) {
        String url = stripTrailingSlash(properties.getBaseUrl()) + "/v1/embeddings";
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", properties.getModel());
        body.put("input", texts);

        RestClient.RequestBodySpec request = restClient.post()
                .uri(url)
                .contentType(MediaType.APPLICATION_JSON);
        if (properties.getApiKey() != null && !properties.getApiKey().isBlank()) {
            request = request.header("Authorization", "Bearer " + properties.getApiKey().trim());
        }
        JsonNode response = request
                .body(body)
                .retrieve()
                .body(JsonNode.class);

        if (response == null || !response.has("data") || !response.get("data").isArray()) {
            throw new VectorSearchUnavailableException("OpenAI 兼容 Embedding API 响应格式异常，缺少 data 字段");
        }
        List<JsonNode> items = new ArrayList<>();
        response.get("data").forEach(items::add);
        items.sort(Comparator.comparingInt(node -> node.path("index").asInt(0)));

        List<float[]> vectors = new ArrayList<>(items.size());
        for (JsonNode item : items) {
            vectors.add(toFloatArray(item.path("embedding")));
        }
        if (vectors.size() != texts.size()) {
            throw new VectorSearchUnavailableException("Embedding API 返回向量数量与输入条数不一致");
        }
        return vectors;
    }

    private float[] toFloatArray(JsonNode arrayNode) {
        if (arrayNode == null || !arrayNode.isArray() || arrayNode.isEmpty()) {
            throw new VectorSearchUnavailableException("Embedding 返回了空向量");
        }
        float[] vector = new float[arrayNode.size()];
        for (int i = 0; i < arrayNode.size(); i++) {
            vector[i] = (float) arrayNode.get(i).asDouble();
        }
        return vector;
    }

    private String stripTrailingSlash(String url) {
        if (url == null) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    @Override
    public String getProvider() {
        return properties.getProvider();
    }

    @Override
    public String getModelName() {
        return properties.getModel();
    }

    @Override
    public int getDimension() {
        return properties.getDimension();
    }
}

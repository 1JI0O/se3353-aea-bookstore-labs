package org.sjtu.se.bookstore.assistant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Component
public class PolicyIndex {

    private static final Logger LOG = LoggerFactory.getLogger(PolicyIndex.class);
    private static final int DIMENSIONS = 2048;
    private static final int CHUNK_LIMIT = 180;
    private static final String SOURCE = "store-policy.txt";
    private final List<Chunk> chunks;
    private final List<double[]> vectors;
    private final Map<String, Double> idf;

    public PolicyIndex(@Value("${assistant.policy.resource:classpath:policy/store-policy.txt}") Resource document) {
        String content;
        try (var input = document.getInputStream()) {
            content = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException("无法加载退换货与会员政策文档", exception);
        }
        chunks = List.copyOf(split(content));
        if (chunks.isEmpty()) {
            throw new IllegalStateException("退换货与会员政策文档没有可检索的内容");
        }
        Map<String, Integer> frequencies = new HashMap<>();
        for (Chunk chunk : chunks) {
            for (String token : new HashSet<>(tokens(chunk.text()))) {
                frequencies.merge(token, 1, Integer::sum);
            }
        }
        idf = new HashMap<>();
        frequencies.forEach((token, count) -> idf.put(token, Math.log(1.0 + (chunks.size() + 1.0) / (count + 1.0))));
        vectors = chunks.stream().map(chunk -> embed(chunk.section() + " " + chunk.text())).toList();
        LOG.info("Policy RAG loaded source={} chunks={} embedding=hashed-character-tfidf dimensions={}",
                SOURCE, chunks.size(), DIMENSIONS);
    }

    public List<Match> search(String query, int limit) {
        if (query == null || query.isBlank() || limit < 1) {
            return List.of();
        }
        double[] queryVector = embed(query);
        List<Match> matches = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            double score = 0;
            for (int dimension = 0; dimension < DIMENSIONS; dimension++) {
                score += queryVector[dimension] * vectors.get(i)[dimension];
            }
            if (!query.contains("未拆") && (query.contains("拆") || query.contains("开封"))
                    && chunks.get(i).section().startsWith("拆封")) {
                score += 0.12;
            }
            if (query.contains("未拆") && chunks.get(i).section().startsWith("未拆")) {
                score += 0.12;
            }
            if (score >= 0.08) {
                Chunk chunk = chunks.get(i);
                matches.add(new Match(chunk.id(), chunk.section(), chunk.text(), SOURCE, Math.round(score * 10000) / 10000.0));
            }
        }
        return matches.stream().sorted(Comparator.comparingDouble(Match::score).reversed())
                .limit(limit).toList();
    }

    public int chunkCount() {
        return chunks.size();
    }

    public int dimensions() {
        return DIMENSIONS;
    }

    public List<Chunk> chunks() {
        return chunks;
    }

    private List<Chunk> split(String content) {
        List<Chunk> result = new ArrayList<>();
        String section = "适用范围";
        for (String paragraph : content.split("\\R\\s*\\R")) {
            String trimmed = paragraph.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("# ")) {
                continue;
            }
            if (trimmed.startsWith("## ")) {
                section = trimmed.substring(3).trim();
                continue;
            }
            StringBuilder buffer = new StringBuilder();
            String[] sentences = trimmed.split("(?<=[。！？；])");
            for (String sentence : sentences) {
                if (!buffer.isEmpty() && buffer.length() + sentence.length() > CHUNK_LIMIT) {
                    result.add(new Chunk("P%02d".formatted(result.size() + 1), section, buffer.toString().trim()));
                    buffer = new StringBuilder();
                }
                buffer.append(sentence);
            }
            if (!buffer.isEmpty()) {
                result.add(new Chunk("P%02d".formatted(result.size() + 1), section, buffer.toString().trim()));
            }
        }
        return result;
    }

    // Local dense hashed TF-IDF embeddings: same vocabulary and normalization for document and query.
    private double[] embed(String text) {
        double[] vector = new double[DIMENSIONS];
        Map<String, Integer> frequencies = new HashMap<>();
        for (String token : tokens(text)) {
            frequencies.merge(token, 1, Integer::sum);
        }
        frequencies.forEach((token, count) -> {
            int position = Math.floorMod(token.hashCode(), DIMENSIONS);
            vector[position] += (1 + Math.log(count)) * idf.getOrDefault(token, Math.log(1.0 + chunks.size()));
        });
        double norm = 0;
        for (double value : vector) {
            norm += value * value;
        }
        if (norm > 0) {
            norm = Math.sqrt(norm);
            for (int i = 0; i < vector.length; i++) {
                vector[i] /= norm;
            }
        }
        return vector;
    }

    private List<String> tokens(String input) {
        String normalized = input.toLowerCase(Locale.ROOT).replaceAll("[^\\p{IsHan}a-z0-9]", " ");
        List<String> result = new ArrayList<>();
        for (String word : normalized.split("\\s+")) {
            if (word.isBlank()) {
                continue;
            }
            if (word.matches("[a-z0-9]+")) {
                result.add(word);
            } else {
                for (int i = 0; i < word.length(); i++) {
                    result.add(word.substring(i, i + 1));
                    if (i + 1 < word.length()) {
                        result.add(word.substring(i, i + 2));
                    }
                }
            }
        }
        return result;
    }

    public record Chunk(String id, String section, String text) {}

    public record Match(String chunkId, String section, String text, String source, double score) {}
}

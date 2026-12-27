package org.sjtu.se.bookstore.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.repository.BookRepository;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Service
public class GuideToolService {

    private final BookRepository books;
    private final PolicyIndex policy;
    private final ObjectMapper json;

    public GuideToolService(BookRepository books, PolicyIndex policy, ObjectMapper json) {
        this.books = books;
        this.policy = policy;
        this.json = json;
    }

    public JsonNode execute(String functionName, JsonNode arguments) {
        if (arguments == null || !arguments.isObject()) {
            return error("INVALID_ARGUMENTS", "工具参数必须是 JSON 对象");
        }
        return switch (functionName) {
            case "search_book_catalog" -> searchBooks(arguments.path("query"));
            case "query_store_policy" -> searchPolicy(arguments.path("query"));
            default -> error("UNKNOWN_FUNCTION", "不支持的工具：" + functionName);
        };
    }

    private JsonNode searchBooks(JsonNode queryNode) {
        String query = readQuery(queryNode);
        if (query == null) {
            return error("INVALID_QUERY", "请提供不超过 120 字的书名、主题或 ISBN 搜索词");
        }
        List<BookScore> matches = books.findAllBooks().stream()
                .map(book -> new BookScore(book, relevance(book, query)))
                .filter(item -> item.score() >= 2)
                .sorted(Comparator.comparingInt(BookScore::score).reversed().thenComparing(item -> item.book().getId()))
                .limit(5).toList();
        ObjectNode result = success();
        result.put("query", query);
        result.put("source", "bookstore_mysql");
        ArrayNode items = result.putArray("books");
        for (BookScore item : matches) {
            Book book = item.book();
            ObjectNode hit = items.addObject();
            hit.put("id", book.getId());
            hit.put("title", book.getTitle());
            hit.put("author", book.getAuthor());
            hit.put("isbn", book.getIsbn());
            hit.put("category", book.getCategory());
            hit.put("description", book.getDescription());
            hit.put("price", book.getPrice());
            hit.put("stock", book.getStock());
        }
        return result;
    }

    private JsonNode searchPolicy(JsonNode queryNode) {
        String query = readQuery(queryNode);
        if (query == null) {
            return error("INVALID_QUERY", "请提供不超过 120 字的退换货或会员政策问题");
        }
        ObjectNode result = success();
        result.put("query", query);
        result.put("embedding", "hashed-character-tfidf");
        ArrayNode hits = result.putArray("matches");
        for (PolicyIndex.Match match : policy.search(query, 3)) {
            ObjectNode hit = hits.addObject();
            hit.put("chunkId", match.chunkId());
            hit.put("section", match.section());
            hit.put("text", match.text());
            hit.put("source", match.source());
            hit.put("score", match.score());
        }
        return result;
    }

    private int relevance(Book book, String query) {
        String title = lower(book.getTitle());
        String isbn = lower(book.getIsbn());
        String description = lower(book.getDescription());
        String category = lower(book.getCategory());
        if (isbn.equals(query) || title.contains(query)) return 20;
        if (description.contains(query) || category.contains(query)) return 12;
        int score = 0;
        for (int i = 0; i + 1 < query.length(); i++) {
            String gram = query.substring(i, i + 2);
            if (gram.isBlank()) continue;
            if (title.contains(gram)) score += 4;
            else if (category.contains(gram)) score += 3;
            else if (description.contains(gram)) score += 2;
        }
        return score;
    }

    private String readQuery(JsonNode node) {
        if (!node.isTextual()) return null;
        String query = node.asText().trim().toLowerCase(Locale.ROOT);
        return query.length() >= 2 && query.length() <= 120 ? query : null;
    }

    private String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }

    private ObjectNode success() {
        return json.createObjectNode().put("success", true);
    }

    private ObjectNode error(String code, String message) {
        return json.createObjectNode().put("success", false).put("errorCode", code).put("message", message);
    }

    private record BookScore(Book book, int score) {}
}

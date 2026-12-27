package org.sjtu.se.bookstore.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.repository.BookRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Optional;

@Service
public class BookstoreToolService {

    public static final String TIMEOUT_TEST_ISBN = "9780000000002";

    private final BookRepository bookRepository;
    private final ObjectMapper objectMapper;

    public BookstoreToolService(BookRepository bookRepository, ObjectMapper objectMapper) {
        this.bookRepository = bookRepository;
        this.objectMapper = objectMapper;
    }

    public JsonNode execute(String functionName, JsonNode arguments) {
        if (arguments == null || !arguments.isObject()) {
            return error("INVALID_ARGUMENTS", "函数参数必须是 JSON 对象", false);
        }
        String rawIsbn = arguments.path("isbn").asText("");
        Optional<String> isbn = normalizeIsbn(rawIsbn);
        if (isbn.isEmpty()) {
            return error(
                    "INVALID_ISBN",
                    "ISBN 格式错误，请提供 10 位或 13 位数字 ISBN（可包含空格或连字符）",
                    false
            );
        }

        return switch (functionName) {
            case "check_inventory" -> checkInventory(isbn.get());
            case "get_competitor_price" -> getCompetitorPrice(isbn.get());
            default -> error("UNKNOWN_FUNCTION", "不支持的函数：" + functionName, false);
        };
    }

    private JsonNode checkInventory(String isbn) {
        Optional<Book> match = bookRepository.findByIsbn(isbn);
        if (match.isEmpty()) {
            return error("BOOK_NOT_FOUND", "电子书城中未找到 ISBN 为 " + isbn + " 的图书", false);
        }

        Book book = match.get();
        ObjectNode result = success();
        result.put("isbn", isbn);
        result.put("title", book.getTitle());
        result.put("stock", book.getStock());
        result.put("available", book.getStock() != null && book.getStock() > 0);
        result.put("source", "bookstore_mysql");
        return result;
    }

    private JsonNode getCompetitorPrice(String isbn) {
        if (TIMEOUT_TEST_ISBN.equals(isbn)) {
            return error("COMPETITOR_TIMEOUT", "模拟竞争对手接口请求超时，请稍后重试", true);
        }

        Optional<Book> match = bookRepository.findByIsbn(isbn);
        BigDecimal basePrice = match.map(Book::getPrice).orElseGet(() -> fallbackPrice(isbn));
        int adjustmentPercent = Math.floorMod(isbn.hashCode(), 17) - 8;
        BigDecimal multiplier = BigDecimal.valueOf(100L + adjustmentPercent, 2);
        BigDecimal price = basePrice.multiply(multiplier).setScale(2, RoundingMode.HALF_UP);

        ObjectNode result = success();
        result.put("isbn", isbn);
        match.ifPresent(book -> result.put("title", book.getTitle()));
        result.put("competitor", "模拟竞争书店");
        result.put("price", price);
        result.put("currency", "CNY");
        result.put("simulated", true);
        return result;
    }

    private BigDecimal fallbackPrice(String isbn) {
        long cents = 2_000L + Math.floorMod(isbn.toLowerCase(Locale.ROOT).hashCode(), 18_001);
        return BigDecimal.valueOf(cents, 2);
    }

    private Optional<String> normalizeIsbn(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String normalized = raw.trim().replace("-", "").replace(" ", "");
        if (!normalized.matches("(?:\\d{10}|\\d{13})")) {
            return Optional.empty();
        }
        return Optional.of(normalized);
    }

    private ObjectNode success() {
        ObjectNode result = objectMapper.createObjectNode();
        result.put("success", true);
        return result;
    }

    private ObjectNode error(String code, String message, boolean retryable) {
        ObjectNode result = objectMapper.createObjectNode();
        result.put("success", false);
        result.put("errorCode", code);
        result.put("message", message);
        result.put("retryable", retryable);
        result.put("suggestedAction", retryable ? "建议用户稍后重试" : "请用户检查并更正 ISBN");
        return result;
    }
}

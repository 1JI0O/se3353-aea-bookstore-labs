package org.sjtu.se.bookstore.service.impl;

import org.sjtu.se.bookstore.config.MilvusProperties;
import org.sjtu.se.bookstore.dto.SemanticSearchItemResponse;
import org.sjtu.se.bookstore.dto.SemanticSearchResponse;
import org.sjtu.se.bookstore.dto.VectorCollectionStatus;
import org.sjtu.se.bookstore.dto.VectorSyncResponse;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.repository.BookRepository;
import org.sjtu.se.bookstore.service.SemanticSearchService;
import org.sjtu.se.bookstore.vector.BookVectorRecord;
import org.sjtu.se.bookstore.vector.EmbeddingClient;
import org.sjtu.se.bookstore.vector.MilvusVectorStore;
import org.sjtu.se.bookstore.vector.VectorSearchHit;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class SemanticSearchServiceImpl implements SemanticSearchService {

    private static final int DEFAULT_TOP_K = 6;
    private static final int MIN_TOP_K = 1;
    private static final int MAX_TOP_K = 20;

    private final BookRepository bookRepository;
    private final EmbeddingClient embeddingClient;
    private final MilvusVectorStore milvusVectorStore;
    private final MilvusProperties milvusProperties;

    public SemanticSearchServiceImpl(BookRepository bookRepository,
                                     EmbeddingClient embeddingClient,
                                     MilvusVectorStore milvusVectorStore,
                                     MilvusProperties milvusProperties) {
        this.bookRepository = bookRepository;
        this.embeddingClient = embeddingClient;
        this.milvusVectorStore = milvusVectorStore;
        this.milvusProperties = milvusProperties;
    }

    @Override
    public SemanticSearchResponse search(String query,
                                         Integer topK,
                                         String category,
                                         BigDecimal minPrice,
                                         BigDecimal maxPrice) {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("请输入自然语言查询描述");
        }
        String normalizedQuery = query.trim();
        int effectiveTopK = normalizeTopK(topK);
        String normalizedCategory = normalizeCategory(category);
        validatePriceRange(minPrice, maxPrice);

        long startNanos = System.nanoTime();
        String filterExpression = buildFilterExpression(normalizedCategory, minPrice, maxPrice);
        float[] queryVector = embeddingClient.embed(normalizedQuery);
        List<VectorSearchHit> hits = milvusVectorStore.search(queryVector, effectiveTopK, filterExpression);

        List<Long> hitBookIds = hits.stream().map(VectorSearchHit::bookId).toList();
        Map<Long, Book> booksById = hitBookIds.isEmpty()
                ? Map.of()
                : bookRepository.findAllById(hitBookIds).stream()
                        .collect(Collectors.toMap(Book::getId, Function.identity(), (left, right) -> left));

        List<SemanticSearchItemResponse> items = new ArrayList<>(hits.size());
        for (VectorSearchHit hit : hits) {
            Book book = booksById.get(hit.bookId());
            if (book != null) {
                items.add(toItemResponse(book, hit.score(), normalizedQuery));
            } else {
                items.add(toFallbackItemResponse(hit, normalizedQuery));
            }
        }

        long latencyMs = Math.max(1L, (System.nanoTime() - startNanos) / 1_000_000L);
        return new SemanticSearchResponse(
                normalizedQuery,
                effectiveTopK,
                normalizedCategory,
                minPrice,
                maxPrice,
                filterExpression,
                embeddingClient.getProvider(),
                embeddingClient.getModelName(),
                queryVector.length,
                milvusProperties.getCollection(),
                "HNSW",
                milvusProperties.getMetricType(),
                latencyMs,
                items.size(),
                items
        );
    }

    @Override
    public VectorCollectionStatus getStatus() {
        List<String> categories = bookRepository.findAll().stream()
                .map(Book::getCategory)
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(c -> !c.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new))
                .stream()
                .toList();

        return milvusVectorStore.getCollectionStatus().withCategories(categories);
    }

    @Override
    public VectorSyncResponse syncAllBooks() {
        long startNanos = System.nanoTime();
        List<Book> books = bookRepository.findAll();
        if (books.isEmpty()) {
            return new VectorSyncResponse(
                    milvusProperties.getCollection(),
                    embeddingClient.getModelName(),
                    embeddingClient.getDimension(),
                    0,
                    0L
            );
        }

        List<String> texts = books.stream().map(this::buildSemanticText).toList();
        List<float[]> vectors = embeddingClient.embedBatch(texts);
        int dimension = vectors.get(0).length;

        List<BookVectorRecord> records = new ArrayList<>(books.size());
        for (int i = 0; i < books.size(); i++) {
            records.add(toVectorRecord(books.get(i), vectors.get(i)));
        }
        int synced = milvusVectorStore.upsertBooks(records);
        long latencyMs = Math.max(1L, (System.nanoTime() - startNanos) / 1_000_000L);
        return new VectorSyncResponse(
                milvusProperties.getCollection(),
                embeddingClient.getModelName(),
                dimension,
                synced,
                latencyMs
        );
    }

    @Override
    public void syncBook(Book book) {
        if (book == null || book.getId() == null) {
            return;
        }
        float[] vector = embeddingClient.embed(buildSemanticText(book));
        milvusVectorStore.upsertBooks(List.of(toVectorRecord(book, vector)));
    }

    @Override
    public void deleteBookVector(Long bookId) {
        if (bookId == null) {
            return;
        }
        milvusVectorStore.deleteBook(bookId);
    }

    @Override
    public String buildSemanticText(Book book) {
        String title = safe(book.getTitle());
        String author = safe(book.getAuthor());
        String category = safe(book.getCategory());
        String description = safe(book.getDescription());
        return "书名：" + title + "\n作者：" + author + "\n分类：" + category + "\n简介：" + description;
    }

    @Override
    public String buildFilterExpression(String category, BigDecimal minPrice, BigDecimal maxPrice) {
        List<String> clauses = new ArrayList<>();
        if (category != null && !category.isBlank()) {
            String escaped = category.trim()
                    .replace("\\", "\\\\")
                    .replace("\"", "\\\"");
            clauses.add("category == \"" + escaped + "\"");
        }
        if (minPrice != null) {
            clauses.add("price >= " + minPrice.stripTrailingZeros().toPlainString());
        }
        if (maxPrice != null) {
            clauses.add("price <= " + maxPrice.stripTrailingZeros().toPlainString());
        }
        return String.join(" and ", clauses);
    }

    private BookVectorRecord toVectorRecord(Book book, float[] vector) {
        double price = book.getPrice() != null ? book.getPrice().doubleValue() : 0.0;
        return new BookVectorRecord(
                book.getId(),
                safe(book.getTitle()),
                safe(book.getAuthor()),
                safe(book.getCategory()),
                price,
                vector
        );
    }

    private SemanticSearchItemResponse toItemResponse(Book book, double rawScore, String query) {
        double roundedScore = round(rawScore, 4);
        double matchPercent = round(Math.max(0.0, Math.min(100.0, rawScore * 100.0)), 1);
        boolean literalMatch = hasLiteralMatch(query, book.getTitle(), book.getDescription());
        return new SemanticSearchItemResponse(
                book.getId(),
                book.getTitle(),
                book.getAuthor(),
                book.getIsbn(),
                book.getPrice(),
                book.getCover(),
                book.getCategory(),
                book.getPublisher(),
                book.getStock(),
                book.getDescription(),
                roundedScore,
                matchPercent,
                literalMatch
        );
    }

    private SemanticSearchItemResponse toFallbackItemResponse(VectorSearchHit hit, String query) {
        double roundedScore = round(hit.score(), 4);
        double matchPercent = round(Math.max(0.0, Math.min(100.0, hit.score() * 100.0)), 1);
        boolean literalMatch = hasLiteralMatch(query, hit.title(), "");
        return new SemanticSearchItemResponse(
                hit.bookId(),
                hit.title(),
                hit.author(),
                null,
                BigDecimal.valueOf(hit.price()).setScale(2, RoundingMode.HALF_UP),
                null,
                hit.category(),
                null,
                0,
                "",
                roundedScore,
                matchPercent,
                literalMatch
        );
    }

    private boolean hasLiteralMatch(String query, String title, String description) {
        String normalizedQuery = query.toLowerCase(Locale.ROOT);
        String corpus = (safe(title) + " " + safe(description)).toLowerCase(Locale.ROOT);
        return corpus.contains(normalizedQuery);
    }

    private int normalizeTopK(Integer topK) {
        if (topK == null) {
            return DEFAULT_TOP_K;
        }
        if (topK < MIN_TOP_K || topK > MAX_TOP_K) {
            throw new IllegalArgumentException("topK 必须在 " + MIN_TOP_K + " 到 " + MAX_TOP_K + " 之间");
        }
        return topK;
    }

    private String normalizeCategory(String category) {
        if (category == null || category.isBlank() || "全部".equals(category.trim()) || "ALL".equalsIgnoreCase(category.trim())) {
            return null;
        }
        return category.trim();
    }

    private void validatePriceRange(BigDecimal minPrice, BigDecimal maxPrice) {
        if (minPrice != null && minPrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("minPrice 不能为负数");
        }
        if (maxPrice != null && maxPrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("maxPrice 不能为负数");
        }
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) {
            throw new IllegalArgumentException("minPrice 不能大于 maxPrice");
        }
    }

    private double round(double value, int scale) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0.0;
        }
        return BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP).doubleValue();
    }

    private String safe(String value) {
        return value == null ? "" : value.trim();
    }
}

package org.sjtu.se.bookstore.service;

import org.sjtu.se.bookstore.dto.SemanticSearchResponse;
import org.sjtu.se.bookstore.dto.VectorCollectionStatus;
import org.sjtu.se.bookstore.dto.VectorSyncResponse;
import org.sjtu.se.bookstore.entity.Book;

import java.math.BigDecimal;

public interface SemanticSearchService {

    SemanticSearchResponse search(String query, Integer topK, String category, BigDecimal minPrice, BigDecimal maxPrice);

    VectorCollectionStatus getStatus();

    VectorSyncResponse syncAllBooks();

    void syncBook(Book book);

    void deleteBookVector(Long bookId);

    String buildSemanticText(Book book);

    String buildFilterExpression(String category, BigDecimal minPrice, BigDecimal maxPrice);
}

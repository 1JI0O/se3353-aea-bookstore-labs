package org.sjtu.se.bookstore.dto;

import java.math.BigDecimal;

/**
 * Book list filters. category + price range is served by the composite index
 * idx_books_category_price (category, price) in the inventory database.
 */
public record BookQuery(String category, BigDecimal minPrice, BigDecimal maxPrice, String keyword, int page, int size) {
}

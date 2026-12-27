package org.sjtu.se.bookstore.dto;

import java.math.BigDecimal;

/**
 * One element of orders.book_snapshot: the book as it was when the order was placed.
 * Later price/title changes in the inventory database do not alter historical orders.
 */
public record OrderBookSnapshot(Long bookId, String title, String author, String isbn, String cover,
                                BigDecimal unitPrice, Integer quantity, BigDecimal subtotal) {
}

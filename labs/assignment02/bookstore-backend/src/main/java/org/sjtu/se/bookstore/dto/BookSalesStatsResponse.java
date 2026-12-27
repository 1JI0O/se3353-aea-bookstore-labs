package org.sjtu.se.bookstore.dto;

import java.math.BigDecimal;

public class BookSalesStatsResponse {

    private Long bookId;
    private String title;
    private String author;
    private Long quantity;
    private BigDecimal amount;

    public BookSalesStatsResponse(Long bookId, String title, String author, Long quantity, BigDecimal amount) {
        this.bookId = bookId;
        this.title = title;
        this.author = author;
        this.quantity = quantity;
        this.amount = amount;
    }

    public Long getBookId() {
        return bookId;
    }

    public String getTitle() {
        return title;
    }

    public String getAuthor() {
        return author;
    }

    public Long getQuantity() {
        return quantity;
    }

    public BigDecimal getAmount() {
        return amount;
    }
}

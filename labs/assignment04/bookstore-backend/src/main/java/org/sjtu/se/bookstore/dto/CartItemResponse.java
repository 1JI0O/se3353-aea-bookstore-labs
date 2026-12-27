package org.sjtu.se.bookstore.dto;

import java.math.BigDecimal;

public class CartItemResponse {

    private Long id;
    private Long bookId;
    private String title;
    private String author;
    private String cover;
    private BigDecimal price;
    private Integer quantity;
    private Integer stock;
    private BigDecimal subtotal;

    public CartItemResponse() {
    }

    public CartItemResponse(Long id, Long bookId, String title, String author, String cover,
                            BigDecimal price, Integer quantity, Integer stock, BigDecimal subtotal) {
        this.id = id;
        this.bookId = bookId;
        this.title = title;
        this.author = author;
        this.cover = cover;
        this.price = price;
        this.quantity = quantity;
        this.stock = stock;
        this.subtotal = subtotal;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getBookId() {
        return bookId;
    }

    public void setBookId(Long bookId) {
        this.bookId = bookId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getAuthor() {
        return author;
    }

    public void setAuthor(String author) {
        this.author = author;
    }

    public String getCover() {
        return cover;
    }

    public void setCover(String cover) {
        this.cover = cover;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public Integer getStock() {
        return stock;
    }

    public void setStock(Integer stock) {
        this.stock = stock;
    }

    public BigDecimal getSubtotal() {
        return subtotal;
    }

    public void setSubtotal(BigDecimal subtotal) {
        this.subtotal = subtotal;
    }
}

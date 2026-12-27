package org.sjtu.se.bookstore.dto;

import java.util.List;

public class CheckoutRequest {

    private List<Long> cartItemIds;
    private Long bookId;
    private Integer quantity;
    private boolean simulateOrderFailure;
    public boolean isSimulateOrderFailure() { return simulateOrderFailure; }
    public void setSimulateOrderFailure(boolean value) { simulateOrderFailure = value; }

    public CheckoutRequest() {
    }

    public List<Long> getCartItemIds() {
        return cartItemIds;
    }

    public void setCartItemIds(List<Long> cartItemIds) {
        this.cartItemIds = cartItemIds;
    }

    public Long getBookId() {
        return bookId;
    }

    public void setBookId(Long bookId) {
        this.bookId = bookId;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }
}

package org.sjtu.se.bookstore.dto;

import java.math.BigDecimal;

public class UserSpendingStatsResponse {

    private Long userId;
    private String username;
    private Long quantity;
    private BigDecimal amount;

    public UserSpendingStatsResponse(Long userId, String username, Long quantity, BigDecimal amount) {
        this.userId = userId;
        this.username = username;
        this.quantity = quantity;
        this.amount = amount;
    }

    public Long getUserId() {
        return userId;
    }

    public String getUsername() {
        return username;
    }

    public Long getQuantity() {
        return quantity;
    }

    public BigDecimal getAmount() {
        return amount;
    }
}

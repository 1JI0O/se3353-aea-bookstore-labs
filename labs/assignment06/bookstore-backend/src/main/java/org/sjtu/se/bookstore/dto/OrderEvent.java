package org.sjtu.se.bookstore.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * JSON message published to the order-events topic. Either bookId + quantity (buy now)
 * or cartItemIds (checkout selected cart items) is set.
 */
public record OrderEvent(String queueId, Long userId, Long bookId, Integer quantity,
                         List<Long> cartItemIds, LocalDateTime submittedAt, boolean simulateOrderFailure) {

    public OrderEvent(String queueId, Long userId, Long bookId, Integer quantity,
                      List<Long> cartItemIds, LocalDateTime submittedAt) {
        this(queueId, userId, bookId, quantity, cartItemIds, submittedAt, false);
    }
    public CheckoutRequest toCheckoutRequest() {
        CheckoutRequest request = new CheckoutRequest();
        request.setSimulateOrderFailure(simulateOrderFailure);
        request.setBookId(bookId);
        request.setQuantity(quantity);
        request.setCartItemIds(cartItemIds);
        return request;
    }

    public boolean fromCart() {
        return cartItemIds != null && !cartItemIds.isEmpty();
    }
}

package org.sjtu.se.bookstore.service;

import org.sjtu.se.bookstore.dto.CheckoutRequest;
import org.sjtu.se.bookstore.dto.OrderResponse;

import java.time.LocalDateTime;
import java.util.List;

public interface OrderService {

    List<OrderResponse> getOrders(Long userId);

    List<OrderResponse> searchOrders(Long userId, LocalDateTime startAt, LocalDateTime endAt, String bookTitle);

    List<OrderResponse> searchAllOrders(LocalDateTime startAt, LocalDateTime endAt, String bookTitle);

    OrderResponse createFromCart(Long userId, CheckoutRequest request);

    OrderResponse createDirect(Long userId, CheckoutRequest request);

    OrderResponse cancelOrder(Long userId, Long orderId);
}

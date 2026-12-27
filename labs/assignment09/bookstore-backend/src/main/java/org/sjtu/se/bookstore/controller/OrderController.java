package org.sjtu.se.bookstore.controller;

import org.sjtu.se.bookstore.dto.ApiResponse;
import org.sjtu.se.bookstore.dto.CheckoutRequest;
import org.sjtu.se.bookstore.dto.OrderResponse;
import org.sjtu.se.bookstore.service.OrderService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.time.LocalDateTime;

/** Orders of one user. Assignment 9 drops assignment 5's Kafka queue: orders are created synchronously again. */
@RestController
@RequestMapping("/api/v1/users/{userId}/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @GetMapping
    public List<OrderResponse> getOrders(@PathVariable Long userId,
                                         @RequestParam(required = false) LocalDateTime startAt,
                                         @RequestParam(required = false) LocalDateTime endAt,
                                         @RequestParam(required = false) String bookTitle) {
        return orderService.searchOrders(userId, startAt, endAt, bookTitle);
    }

    /** Checkout the selected cart items: {"cartItemIds":[1,2]}. */
    @PostMapping
    public OrderResponse createFromCart(@PathVariable Long userId, @RequestBody CheckoutRequest request) {
        return orderService.createFromCart(userId, request);
    }

    /** Buy one book directly from its detail page: {"bookId":4,"quantity":1}. */
    @PostMapping("/direct")
    public OrderResponse createDirect(@PathVariable Long userId, @RequestBody CheckoutRequest request) {
        return orderService.createDirect(userId, request);
    }

    @PostMapping("/{orderId}/cancel")
    public OrderResponse cancelOrder(@PathVariable Long userId, @PathVariable Long orderId) {
        return orderService.cancelOrder(userId, orderId);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> handleIllegalArgument(IllegalArgumentException exception) {
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.fail(exception.getMessage()));
    }
}

package org.sjtu.se.bookstore.controller;

import org.sjtu.se.bookstore.dto.OrderResponse;
import org.sjtu.se.bookstore.service.OrderService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/orders")
public class AdminOrderController {

    private final OrderService orderService;

    public AdminOrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @GetMapping
    public List<OrderResponse> getOrders(@RequestParam(required = false) LocalDateTime startAt,
                                         @RequestParam(required = false) LocalDateTime endAt,
                                         @RequestParam(required = false) String bookTitle) {
        return orderService.searchAllOrders(startAt, endAt, bookTitle);
    }
}

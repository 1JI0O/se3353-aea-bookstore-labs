package org.sjtu.se.bookstore.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.sjtu.se.bookstore.dto.ApiResponse;
import org.sjtu.se.bookstore.dto.CheckoutRequest;
import org.sjtu.se.bookstore.dto.OrderTicketResponse;
import org.sjtu.se.bookstore.messaging.OrderQueueUnavailableException;
import org.sjtu.se.bookstore.security.JwtPrincipal;
import org.sjtu.se.bookstore.service.OrderQueueService;
import org.sjtu.se.bookstore.sse.OrderStreamRegistry;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.net.URI;
import java.util.NoSuchElementException;

/** Queued ordering for promotions: 202 + queue ID now, the result later over SSE. */
@RestController
@RequestMapping("/api/orders")
public class OrderQueueController {

    private final OrderQueueService orderQueueService;
    private final OrderStreamRegistry streams;

    public OrderQueueController(OrderQueueService orderQueueService, OrderStreamRegistry streams) {
        this.orderQueueService = orderQueueService;
        this.streams = streams;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<OrderTicketResponse>> submit(@RequestBody CheckoutRequest request,
                                                                   HttpServletRequest http) {
        OrderTicketResponse ticket = orderQueueService.submit(currentUserId(http), request);
        return ResponseEntity.accepted()
                .location(URI.create("/api/orders/" + ticket.queueId()))
                .body(ApiResponse.ok("订单已进入排队队列", ticket));
    }

    @GetMapping("/{queueId}")
    public ApiResponse<OrderTicketResponse> getTicket(@PathVariable String queueId, HttpServletRequest http) {
        return ApiResponse.ok("查询成功", orderQueueService.getTicket(currentUserId(http), queueId));
    }

    @GetMapping(path = "/{queueId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> stream(@PathVariable String queueId, HttpServletRequest http) {
        long userId = currentUserId(http);
        // 404 for unknown or foreign queue IDs before any stream is opened.
        orderQueueService.getTicket(userId, queueId);
        SseEmitter emitter = streams.open(queueId, () -> orderQueueService.getTicket(userId, queueId));
        return ResponseEntity.ok()
                .header("Cache-Control", "no-cache")
                .header("X-Accel-Buffering", "no")
                .body(emitter);
    }

    private static long currentUserId(HttpServletRequest http) {
        return ((JwtPrincipal) http.getUserPrincipal()).userId();
    }

    // Content type is preset so the JSON error is written even when the client accepts only text/event-stream.
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> handleIllegalArgument(IllegalArgumentException exception) {
        return error(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotFound(NoSuchElementException exception) {
        return error(HttpStatus.NOT_FOUND, exception.getMessage());
    }

    @ExceptionHandler(OrderQueueUnavailableException.class)
    public ResponseEntity<ApiResponse<Void>> handleQueueUnavailable(OrderQueueUnavailableException exception) {
        return error(HttpStatus.SERVICE_UNAVAILABLE, exception.getMessage());
    }

    private static ResponseEntity<ApiResponse<Void>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(ApiResponse.fail(message));
    }
}

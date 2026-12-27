package org.sjtu.se.bookstore.dto;

import org.sjtu.se.bookstore.entity.OrderTicket;
import org.sjtu.se.bookstore.entity.OrderTicketStatus;

import java.time.LocalDateTime;

/** Body of the 202 response, of GET /api/orders/{id}, and of every SSE event. */
public record OrderTicketResponse(String queueId, OrderTicketStatus status, String message,
                                  Long orderId, String orderNo, String streamUrl,
                                  LocalDateTime createdAt, LocalDateTime updatedAt) {

    public static OrderTicketResponse from(OrderTicket ticket, String orderNo) {
        return new OrderTicketResponse(ticket.getId(), ticket.getStatus(), ticket.getMessage(),
                ticket.getOrderId(), orderNo, "/api/orders/" + ticket.getId() + "/stream",
                ticket.getCreatedAt(), ticket.getUpdatedAt());
    }
}

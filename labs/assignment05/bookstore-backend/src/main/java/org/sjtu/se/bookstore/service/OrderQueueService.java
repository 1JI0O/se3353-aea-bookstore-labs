package org.sjtu.se.bookstore.service;

import org.sjtu.se.bookstore.dto.CheckoutRequest;
import org.sjtu.se.bookstore.dto.OrderEvent;
import org.sjtu.se.bookstore.dto.OrderTicketResponse;

/** Queued (asynchronous) ordering: HTTP submits, the Kafka consumer processes, SSE reports. */
public interface OrderQueueService {

    /** Validates the request shape, publishes an order event and returns the QUEUED ticket. */
    OrderTicketResponse submit(Long userId, CheckoutRequest request);

    /** @throws java.util.NoSuchElementException if the ticket does not exist or belongs to another user */
    OrderTicketResponse getTicket(Long userId, String queueId);

    /** Called by the Kafka consumer: simulated slow stock deduction, then success or failure. */
    void process(OrderEvent event);

    void markFailed(OrderEvent event, String message);
}

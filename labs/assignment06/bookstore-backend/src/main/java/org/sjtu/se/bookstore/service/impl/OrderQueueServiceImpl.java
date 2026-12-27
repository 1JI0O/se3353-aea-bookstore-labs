package org.sjtu.se.bookstore.service.impl;

import org.sjtu.se.bookstore.dto.CheckoutRequest;
import org.sjtu.se.bookstore.dto.OrderEvent;
import org.sjtu.se.bookstore.dto.OrderResponse;
import org.sjtu.se.bookstore.dto.OrderTicketResponse;
import org.sjtu.se.bookstore.entity.Order;
import org.sjtu.se.bookstore.entity.OrderTicket;
import org.sjtu.se.bookstore.entity.OrderTicketStatus;
import org.sjtu.se.bookstore.messaging.OrderEventProducer;
import org.sjtu.se.bookstore.messaging.OrderQueueUnavailableException;
import org.sjtu.se.bookstore.repository.OrderRepository;
import org.sjtu.se.bookstore.repository.OrderTicketRepository;
import org.sjtu.se.bookstore.service.OrderQueueService;
import org.sjtu.se.bookstore.service.OrderService;
import org.sjtu.se.bookstore.sse.OrderStreamRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
public class OrderQueueServiceImpl implements OrderQueueService {

    private static final Logger log = LoggerFactory.getLogger(OrderQueueServiceImpl.class);

    private final OrderTicketRepository ticketRepository;
    private final OrderRepository orderRepository;
    private final org.sjtu.se.bookstore.transaction.DistributedOrderTransaction distributedOrder;
    private final boolean failureEnabled;
    private final OrderEventProducer producer;
    private final OrderStreamRegistry streams;
    private final TransactionTemplate transactions;
    private final long processingDelayMs;

    public OrderQueueServiceImpl(OrderTicketRepository ticketRepository, OrderRepository orderRepository,
                                 org.sjtu.se.bookstore.transaction.DistributedOrderTransaction distributedOrder, OrderEventProducer producer,
                                 @Value("${bookstore.demo.failure-enabled}") boolean failureEnabled,
                                 OrderStreamRegistry streams, TransactionTemplate transactions,
                                 @Value("${bookstore.order.processing-delay-ms}") long processingDelayMs) {
        this.ticketRepository = ticketRepository;
        this.orderRepository = orderRepository;
        this.distributedOrder = distributedOrder;
        this.failureEnabled = failureEnabled;
        this.producer = producer;
        this.streams = streams;
        this.transactions = transactions;
        this.processingDelayMs = processingDelayMs;
    }

    @Override
    public OrderTicketResponse submit(Long userId, CheckoutRequest request) {
        if (request.isSimulateOrderFailure() && !failureEnabled) {
            throw new IllegalArgumentException("故障注入未开启；演示时设置 DEMO_FAILURE_ENABLED=true");
        }
        LocalDateTime now = now();
        OrderEvent event = toEvent(UUID.randomUUID().toString(), userId, request, now);

        OrderTicket ticket = new OrderTicket();
        ticket.setId(event.queueId());
        ticket.setUserId(userId);
        ticket.setStatus(OrderTicketStatus.QUEUED);
        ticket.setMessage("订单已进入排队队列");
        ticket.setCreatedAt(now);
        ticket.setUpdatedAt(now);
        // Saved before publishing, so the consumer always finds the ticket it has to update.
        ticketRepository.save(ticket);

        try {
            producer.send(event);
        } catch (OrderQueueUnavailableException exception) {
            // The record may still reach the broker after the timeout, so only fail a ticket that no
            // consumer has finished; transition() takes the same row lock as the consumer.
            if (transition(event.queueId(), OrderTicketStatus.FAILED, exception.getMessage()) != null) {
                throw exception;
            }
        }
        return OrderTicketResponse.from(ticket, null);
    }

    @Override
    public OrderTicketResponse getTicket(Long userId, String queueId) {
        return ticketRepository.findById(queueId)
                .filter(ticket -> ticket.getUserId().equals(userId))
                .map(ticket -> OrderTicketResponse.from(ticket, orderNoOf(ticket.getOrderId())))
                .orElseThrow(() -> new NoSuchElementException("排队订单不存在"));
    }

    @Override
    public void process(OrderEvent event) {
        OrderTicket ticket = ticketRepository.findById(event.queueId()).orElse(null);
        if (ticket == null) {
            log.warn("No ticket for queueId={}, event skipped", event.queueId());
            return;
        }
        if (ticket.getStatus().isTerminal()) {
            // Kafka delivers at least once; a redelivered event must not create a second order.
            log.info("queueId={} is already {}, duplicate delivery skipped", event.queueId(), ticket.getStatus());
            return;
        }
        publish(transition(event.queueId(), OrderTicketStatus.PROCESSING, "正在扣减库存"));

        simulateSlowStockDeduction();

        OrderTicketResponse result;
        try {
            result = distributedOrder.execute(event);
        } catch (IllegalArgumentException | org.sjtu.se.bookstore.transaction.SimulatedOrderFailureException rejected) {
            // Seata's proxy has completed rollback before this catch executes.
            log.warn("GLOBAL_ORDER_REJECTED queueId={}", event.queueId(), rejected);
            result = transition(event.queueId(), OrderTicketStatus.FAILED, rejected.getMessage());
        }
        publish(result);
    }

    @Override
    public void markFailed(OrderEvent event, String message) {
        try {
            publish(transition(event.queueId(), OrderTicketStatus.FAILED, message));
        } catch (RuntimeException exception) {
            log.error("Could not mark queueId={} as failed", event.queueId(), exception);
        }
    }

    /** Returns null when the ticket had already reached a final status. */
    private OrderTicketResponse transition(String queueId, OrderTicketStatus status, String message) {
        return transactions.execute(tx -> {
            OrderTicket ticket = ticketRepository.findByIdForUpdate(queueId).orElseThrow();
            if (ticket.getStatus().isTerminal()) {
                return null;
            }
            ticket.setStatus(status);
            ticket.setMessage(message);
            ticket.setUpdatedAt(now());
            return OrderTicketResponse.from(ticket, null);
        });
    }

    /** Called only after the transaction committed, so clients never see a result that is rolled back. */
    private void publish(OrderTicketResponse ticket) {
        if (ticket != null) {
            log.info("queueId={} -> {} ({})", ticket.queueId(), ticket.status(), ticket.message());
            streams.publish(ticket);
        }
    }

    private void simulateSlowStockDeduction() {
        try {
            Thread.sleep(Math.max(0, processingDelayMs));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("订单处理被中断", exception);
        }
    }

    /** Millisecond precision, matching the DATETIME(3) columns, so responses equal what is stored. */
    private static LocalDateTime now() {
        return LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS);
    }

    private String orderNoOf(Long orderId) {
        return orderId == null ? null : orderRepository.findById(orderId).map(Order::getOrderNo).orElse(null);
    }

    private static OrderEvent toEvent(String queueId, Long userId, CheckoutRequest request, LocalDateTime now) {
        List<Long> cartItemIds = request.getCartItemIds();
        boolean fromCart = cartItemIds != null && !cartItemIds.isEmpty();
        if (fromCart == (request.getBookId() != null)) {
            throw new IllegalArgumentException("请提供 bookId 和 quantity，或提供 cartItemIds（二选一）");
        }
        if (fromCart) {
            if (cartItemIds.contains(null)) {
                throw new IllegalArgumentException("购物车条目 ID 不能为空");
            }
            return new OrderEvent(queueId, userId, null, null, List.copyOf(cartItemIds), now, request.isSimulateOrderFailure());
        }
        if (request.getQuantity() == null || request.getQuantity() < 1) {
            throw new IllegalArgumentException("数量必须大于 0");
        }
        return new OrderEvent(queueId, userId, request.getBookId(), request.getQuantity(), null, now, request.isSimulateOrderFailure());
    }
}

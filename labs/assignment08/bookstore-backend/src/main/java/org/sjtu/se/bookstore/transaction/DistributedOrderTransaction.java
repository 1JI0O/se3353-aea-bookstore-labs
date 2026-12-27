package org.sjtu.se.bookstore.transaction;

import org.apache.seata.core.context.RootContext;
import org.apache.seata.spring.annotation.GlobalTransactional;
import org.sjtu.se.bookstore.dto.OrderEvent;
import org.sjtu.se.bookstore.dto.OrderTicketResponse;
import org.sjtu.se.bookstore.entity.OrderTicketStatus;
import org.sjtu.se.bookstore.repository.OrderTicketRepository;
import org.sjtu.se.bookstore.service.OrderService;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/** A separate bean ensures the Seata proxy surrounds the WHOLE local transaction, including commit. */
@Service
public class DistributedOrderTransaction {
    private final TransactionTemplate transactions;
    private final OrderTicketRepository tickets;
    private final OrderService orders;
    public DistributedOrderTransaction(TransactionTemplate transactions, OrderTicketRepository tickets, OrderService orders) {
        this.transactions = transactions; this.tickets = tickets; this.orders = orders;
    }
    @GlobalTransactional(name = "bookstore-place-order", rollbackFor = Exception.class, timeoutMills = 60000)
    public OrderTicketResponse execute(OrderEvent event) {
        LoggerFactory.getLogger(getClass()).info("GLOBAL_BEGIN queueId={} xid={}", event.queueId(), RootContext.getXID());
        return transactions.execute(tx -> {
            var ticket = tickets.findByIdForUpdate(event.queueId()).orElseThrow();
            if (ticket.getStatus().isTerminal()) return null;
            var order = event.fromCart() ? orders.createFromCart(event.userId(), event.toCheckoutRequest())
                    : orders.createDirect(event.userId(), event.toCheckoutRequest());
            ticket.setStatus(OrderTicketStatus.SUCCEEDED);
            ticket.setMessage("下单成功，库存与订单已提交");
            ticket.setOrderId(order.getId());
            ticket.setUpdatedAt(LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS));
            return OrderTicketResponse.from(ticket, order.getOrderNo());
        });
    }
}

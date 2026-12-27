package org.sjtu.se.bookstore.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.sjtu.se.bookstore.dto.OrderEvent;
import org.sjtu.se.bookstore.service.OrderQueueService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class OrderEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrderEventConsumer.class);

    private final OrderQueueService orderQueueService;

    public OrderEventConsumer(OrderQueueService orderQueueService) {
        this.orderQueueService = orderQueueService;
    }

    /** Runs on the listener container's consumer threads, never on an HTTP request thread. */
    @KafkaListener(id = "order-consumer", topics = "${bookstore.kafka.order-topic}",
            groupId = "${bookstore.kafka.consumer-group}", containerFactory = "orderListenerFactory")
    public void onOrderEvent(ConsumerRecord<String, OrderEvent> record) {
        OrderEvent event = record.value();
        if (event == null || event.queueId() == null) {
            // A JSON "null" or an event without a queue ID cannot be tied to any ticket.
            log.warn("Skipping order event without queue ID at {}-{}@{}", record.topic(), record.partition(),
                    record.offset());
            return;
        }
        log.info("Consumed order event queueId={} from {}-{}@{} on thread {}", event.queueId(),
                record.topic(), record.partition(), record.offset(), Thread.currentThread().getName());
        orderQueueService.process(event);
    }
}

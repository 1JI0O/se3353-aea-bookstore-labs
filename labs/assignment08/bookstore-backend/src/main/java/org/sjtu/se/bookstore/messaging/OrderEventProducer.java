package org.sjtu.se.bookstore.messaging;

import org.apache.kafka.clients.producer.RecordMetadata;
import org.sjtu.se.bookstore.dto.OrderEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Component
public class OrderEventProducer {

    private static final Logger log = LoggerFactory.getLogger(OrderEventProducer.class);

    private final KafkaTemplate<String, OrderEvent> kafkaTemplate;
    private final String topic;
    private final long sendTimeoutMs;

    public OrderEventProducer(KafkaTemplate<String, OrderEvent> kafkaTemplate,
                              @Value("${bookstore.kafka.order-topic}") String topic,
                              @Value("${bookstore.kafka.send-timeout-ms}") long sendTimeoutMs) {
        this.kafkaTemplate = kafkaTemplate;
        this.topic = topic;
        this.sendTimeoutMs = sendTimeoutMs;
    }

    /** Connects the producer at startup, so the first customer does not pay for fetching broker metadata. */
    @EventListener(ApplicationReadyEvent.class)
    public void warmUp() {
        try {
            log.info("Kafka producer ready, topic {} has {} partitions", topic, kafkaTemplate.partitionsFor(topic).size());
        } catch (Exception exception) {
            log.warn("Kafka is not reachable yet; orders will be rejected with 503 until it is: {}", exception.toString());
        }
    }

    /**
     * Waits only for the broker acknowledgement (milliseconds), never for order processing,
     * so a 202 response means the event is durably queued.
     */
    public RecordMetadata send(OrderEvent event) {
        // Keyed by user: one user's orders share a partition and are processed in submission order.
        String key = String.valueOf(event.userId());
        try {
            RecordMetadata metadata = kafkaTemplate.send(topic, key, event)
                    .get(sendTimeoutMs, TimeUnit.MILLISECONDS)
                    .getRecordMetadata();
            log.info("Produced order event queueId={} key={} -> {}-{}@{}", event.queueId(), key,
                    metadata.topic(), metadata.partition(), metadata.offset());
            return metadata;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new OrderQueueUnavailableException(exception);
        } catch (Exception exception) {
            log.warn("Kafka did not accept order event queueId={}: {}", event.queueId(), exception.toString());
            throw new OrderQueueUnavailableException(exception);
        }
    }
}

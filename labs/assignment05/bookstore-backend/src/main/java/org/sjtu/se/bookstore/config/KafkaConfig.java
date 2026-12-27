package org.sjtu.se.bookstore.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.sjtu.se.bookstore.dto.OrderEvent;
import org.sjtu.se.bookstore.service.OrderQueueService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.util.backoff.FixedBackOff;

import java.util.HashMap;
import java.util.Map;

/** Producer, consumer and topic for order-events, configured explicitly instead of via auto-configuration. */
@Configuration
public class KafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConfig.class);

    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrapServers;

    @Bean
    public NewTopic orderEventsTopic(@Value("${bookstore.kafka.order-topic}") String topic,
                                     @Value("${bookstore.kafka.order-topic-partitions}") int partitions) {
        // KafkaAdmin creates the topic at startup if it does not exist yet.
        return TopicBuilder.name(topic).partitions(partitions).replicas(1).build();
    }

    @Bean
    public ProducerFactory<String, OrderEvent> orderEventProducerFactory(
            ObjectMapper objectMapper, @Value("${bookstore.kafka.send-timeout-ms}") int sendTimeoutMs) {
        Map<String, Object> props = new HashMap<>();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ProducerConfig.ACKS_CONFIG, "all");
        props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        // Fail fast when the broker is down instead of blocking the HTTP request for the 60 s default.
        props.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, sendTimeoutMs);
        props.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, sendTimeoutMs);
        props.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, sendTimeoutMs * 2);
        // Spring's ObjectMapper writes LocalDateTime as ISO text; no Java type headers on the wire.
        return new DefaultKafkaProducerFactory<>(props, new StringSerializer(),
                new JsonSerializer<OrderEvent>(objectMapper).noTypeInfo());
    }

    @Bean
    public KafkaTemplate<String, OrderEvent> orderEventKafkaTemplate(ProducerFactory<String, OrderEvent> factory) {
        return new KafkaTemplate<>(factory);
    }

    @Bean
    public ConsumerFactory<String, OrderEvent> orderEventConsumerFactory(
            ObjectMapper objectMapper, @Value("${bookstore.kafka.consumer-group}") String groupId) {
        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        // Offsets are committed by the listener container only after an order has been handled.
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        props.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 10);
        JsonDeserializer<OrderEvent> json = new JsonDeserializer<>(OrderEvent.class, objectMapper, false);
        // A malformed message becomes a DeserializationException for the error handler, not a poison pill.
        return new DefaultKafkaConsumerFactory<>(props, new StringDeserializer(),
                new ErrorHandlingDeserializer<>(json));
    }

    @Bean
    public DefaultErrorHandler orderEventErrorHandler(OrderQueueService orderQueueService) {
        // Business failures (e.g. out of stock) are handled in the service; this covers infrastructure
        // errors such as an unreachable database: retry twice, then report the ticket as failed.
        return new DefaultErrorHandler((record, exception) -> {
            log.error("Giving up on order event at {}-{}@{}", record.topic(), record.partition(),
                    record.offset(), exception);
            if (record.value() instanceof OrderEvent event) {
                orderQueueService.markFailed(event, "系统处理失败，请稍后重新下单");
            }
        }, new FixedBackOff(1000L, 2));
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, OrderEvent> orderListenerFactory(
            ConsumerFactory<String, OrderEvent> consumerFactory, DefaultErrorHandler orderEventErrorHandler,
            @Value("${bookstore.kafka.consumer-concurrency}") int concurrency) {
        var factory = new ConcurrentKafkaListenerContainerFactory<String, OrderEvent>();
        factory.setConsumerFactory(consumerFactory);
        // One consumer thread per partition.
        factory.setConcurrency(concurrency);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        factory.setCommonErrorHandler(orderEventErrorHandler);
        return factory;
    }
}

package org.sjtu.se.bookstore.messaging;

/** Kafka did not acknowledge the order event in time; the client gets 503. */
public class OrderQueueUnavailableException extends RuntimeException {

    public OrderQueueUnavailableException(Throwable cause) {
        super("订单队列暂不可用，请稍后重试", cause);
    }
}

package org.sjtu.se.bookstore.sse;

import org.sjtu.se.bookstore.dto.OrderTicketResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/** Open SSE connections per queue ID; the order consumer pushes status changes through here. */
@Component
public class OrderStreamRegistry {

    private final Map<String, Set<Subscriber>> subscribers = new ConcurrentHashMap<>();
    private final long timeoutMs;

    public OrderStreamRegistry(@Value("${bookstore.order.stream-timeout-ms}") long timeoutMs) {
        this.timeoutMs = timeoutMs;
    }

    /**
     * Registers a stream and immediately sends the current status. Registering before reading means
     * a status committed in between is either pushed or read here, so a late subscriber never misses
     * the result; the subscriber drops whichever copy arrives second.
     */
    public SseEmitter open(String queueId, Supplier<OrderTicketResponse> currentStatus) {
        Subscriber subscriber = new Subscriber(new SseEmitter(timeoutMs));
        subscribers.computeIfAbsent(queueId, key -> ConcurrentHashMap.newKeySet()).add(subscriber);
        subscriber.emitter.onCompletion(() -> remove(queueId, subscriber));
        subscriber.emitter.onTimeout(subscriber.emitter::complete);
        subscriber.emitter.onError(error -> remove(queueId, subscriber));
        try {
            subscriber.send(currentStatus.get());
        } catch (RuntimeException exception) {
            // The emitter never reaches Spring, so nothing would ever time it out or remove it.
            remove(queueId, subscriber);
            throw exception;
        }
        return subscriber.emitter;
    }

    /** Pushes to every client watching this queue ID; a final status also closes their streams. */
    public void publish(OrderTicketResponse ticket) {
        for (Subscriber subscriber : subscribers.getOrDefault(ticket.queueId(), Set.of())) {
            subscriber.send(ticket);
        }
    }

    /** SSE comment lines keep idle connections open while an order waits behind others in the queue. */
    @Scheduled(fixedDelayString = "${bookstore.order.stream-heartbeat-ms}")
    public void heartbeat() {
        subscribers.forEach((queueId, watchers) -> watchers.forEach(subscriber -> {
            if (!subscriber.heartbeat()) {
                remove(queueId, subscriber);
            }
        }));
    }

    private void remove(String queueId, Subscriber subscriber) {
        subscribers.computeIfPresent(queueId, (key, watchers) -> {
            watchers.remove(subscriber);
            return watchers.isEmpty() ? null : watchers;
        });
    }

    private static final class Subscriber {

        private final SseEmitter emitter;
        // A lock instead of synchronized: callers include virtual threads, which synchronized would pin
        // to their carrier thread during the blocking socket write (Java 21).
        private final ReentrantLock lock = new ReentrantLock();
        private int lastOrdinal = -1;

        private Subscriber(SseEmitter emitter) {
            this.emitter = emitter;
        }

        /** Statuses only move forward (QUEUED, PROCESSING, final), so older or repeated ones are skipped. */
        void send(OrderTicketResponse ticket) {
            lock.lock();
            try {
                if (ticket.status().ordinal() <= lastOrdinal) {
                    return;
                }
                lastOrdinal = ticket.status().ordinal();
                String status = ticket.status().name().toLowerCase(Locale.ROOT);
                emitter.send(SseEmitter.event()
                        .id(ticket.queueId() + ":" + status)
                        .name(status)
                        .data(ticket, MediaType.APPLICATION_JSON));
                if (ticket.status().isTerminal()) {
                    emitter.complete();
                }
            } catch (IOException | IllegalStateException ignored) {
                // Client went away or the stream was already completed; the callbacks remove it.
            } finally {
                lock.unlock();
            }
        }

        boolean heartbeat() {
            lock.lock();
            try {
                emitter.send(SseEmitter.event().comment("keep-alive"));
                return true;
            } catch (IOException | IllegalStateException exception) {
                return false;
            } finally {
                lock.unlock();
            }
        }
    }
}

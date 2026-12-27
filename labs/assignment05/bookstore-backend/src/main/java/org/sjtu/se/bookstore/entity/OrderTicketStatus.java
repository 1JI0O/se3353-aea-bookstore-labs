package org.sjtu.se.bookstore.entity;

/** Lifecycle of a queued order: QUEUED -> PROCESSING -> SUCCEEDED | FAILED. */
public enum OrderTicketStatus {
    QUEUED,
    PROCESSING,
    SUCCEEDED,
    FAILED;

    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED;
    }
}

package org.sjtu.se.bookstore.document;

/** Snapshot of a MySQL user embedded in a review or reply: { userId: Long, username: String }. */
public record UserRef(Long userId, String username) {
}

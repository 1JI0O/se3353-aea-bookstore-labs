package org.sjtu.se.bookstore.service;

/** The signed-in user may not modify this resource (HTTP 403). */
public class ForbiddenOperationException extends RuntimeException {

    public ForbiddenOperationException(String message) {
        super(message);
    }
}

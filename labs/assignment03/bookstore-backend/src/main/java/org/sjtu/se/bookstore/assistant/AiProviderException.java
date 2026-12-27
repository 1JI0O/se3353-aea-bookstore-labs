package org.sjtu.se.bookstore.assistant;

public class AiProviderException extends RuntimeException {

    private final boolean timeout;

    public AiProviderException(String message, boolean timeout) {
        super(message);
        this.timeout = timeout;
    }

    public AiProviderException(String message, boolean timeout, Throwable cause) {
        super(message, cause);
        this.timeout = timeout;
    }

    public boolean isTimeout() {
        return timeout;
    }
}

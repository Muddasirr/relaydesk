package io.github.muddasirr.relaydesk.triage;

/** The model is temporarily unavailable (rate limit, overload, 5xx, network). The message is retried, then dead-lettered. */
public class TransientTriageException extends RuntimeException {

    public TransientTriageException(String message, Throwable cause) {
        super(message, cause);
    }
}

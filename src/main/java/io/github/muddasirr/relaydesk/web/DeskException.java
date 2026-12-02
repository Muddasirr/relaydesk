package io.github.muddasirr.relaydesk.web;

import org.springframework.http.HttpStatus;

public class DeskException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public DeskException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }

    public static DeskException notFound(String what) {
        return new DeskException(HttpStatus.NOT_FOUND, "NOT_FOUND", what + " not found");
    }

    public static DeskException conflict(String code, String message) {
        return new DeskException(HttpStatus.CONFLICT, code, message);
    }
}

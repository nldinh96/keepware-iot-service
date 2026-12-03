package com.kepware.iot.kepware;

import org.springframework.http.HttpStatusCode;

public class KepwareException extends RuntimeException {

    private final HttpStatusCode statusCode;

    public KepwareException(String message) {
        super(message);
        this.statusCode = null;
    }

    public KepwareException(String message, HttpStatusCode statusCode) {
        super(message);
        this.statusCode = statusCode;
    }

    public KepwareException(String message, Throwable cause) {
        super(message, cause);
        this.statusCode = null;
    }

    public HttpStatusCode getStatusCode() {
        return statusCode;
    }
}

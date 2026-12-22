package io.nexuspay.common.error;

import org.springframework.http.HttpStatus;

public class NexusPayException extends RuntimeException {

    private final HttpStatus status;
    private final String errorCode;

    public NexusPayException(HttpStatus status, String errorCode, String message) {
        super(message);
        this.status = status;
        this.errorCode = errorCode;
    }

    public NexusPayException(HttpStatus status, String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.errorCode = errorCode;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }
}

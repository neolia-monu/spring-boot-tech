package io.nexuspay.common.error;

import org.springframework.http.HttpStatus;

public class IdempotencyConflictException extends NexusPayException {

    public IdempotencyConflictException(String message) {
        super(HttpStatus.CONFLICT, "idempotency-conflict", message);
    }
}

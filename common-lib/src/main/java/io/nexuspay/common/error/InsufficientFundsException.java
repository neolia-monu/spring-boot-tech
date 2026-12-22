package io.nexuspay.common.error;

import org.springframework.http.HttpStatus;

public class InsufficientFundsException extends NexusPayException {

    public InsufficientFundsException(String message) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "insufficient-funds", message);
    }
}

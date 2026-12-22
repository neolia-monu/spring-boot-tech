package io.nexuspay.settlement.exception;

public class TransientSettlementException extends RuntimeException {

    public TransientSettlementException(String message) {
        super(message);
    }

    public TransientSettlementException(String message, Throwable cause) {
        super(message, cause);
    }
}

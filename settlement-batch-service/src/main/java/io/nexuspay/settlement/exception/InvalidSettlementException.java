package io.nexuspay.settlement.exception;

public class InvalidSettlementException extends RuntimeException {

    public InvalidSettlementException(String message) {
        super(message);
    }

    public InvalidSettlementException(String message, Throwable cause) {
        super(message, cause);
    }
}

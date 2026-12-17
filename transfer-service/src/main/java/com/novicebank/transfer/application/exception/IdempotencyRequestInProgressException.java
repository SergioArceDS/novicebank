package com.novicebank.transfer.application.exception;

public class IdempotencyRequestInProgressException extends RuntimeException {

    public IdempotencyRequestInProgressException(Throwable cause) {
        super("A request with the same idempotency key is still being processed.", cause);
    }
}

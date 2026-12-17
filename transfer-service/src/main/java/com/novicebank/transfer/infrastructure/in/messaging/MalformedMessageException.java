package com.novicebank.transfer.infrastructure.in.messaging;

public class MalformedMessageException extends RuntimeException {

    MalformedMessageException(String message) {
        super(message);
    }
}

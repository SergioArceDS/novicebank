package com.novicebank.account.infrastructure.in.messaging;

public class MalformedMessageException extends RuntimeException {

    MalformedMessageException(String message) {
        super(message);
    }
}

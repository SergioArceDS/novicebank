package com.novicebank.notification.client;

public class ExternalServiceException extends RuntimeException {

    public ExternalServiceException(String safeMessage) {
        super(safeMessage);
    }
}

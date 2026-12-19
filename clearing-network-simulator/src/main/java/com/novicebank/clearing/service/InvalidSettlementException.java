package com.novicebank.clearing.service;

public class InvalidSettlementException extends RuntimeException {

    private final String field;

    public InvalidSettlementException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}

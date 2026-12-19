package com.novicebank.clearing.service;

public class ReferenceConflictException extends RuntimeException {

    public ReferenceConflictException() {
        super("The reference was already used for a payment with different content.");
    }
}

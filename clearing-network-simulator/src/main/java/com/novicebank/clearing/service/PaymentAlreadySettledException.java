package com.novicebank.clearing.service;

public class PaymentAlreadySettledException extends RuntimeException {

    public PaymentAlreadySettledException() {
        super("The payment already has a final result.");
    }
}

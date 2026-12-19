package com.novicebank.clearing.service;

public class PaymentNotFoundException extends RuntimeException {

    public PaymentNotFoundException() {
        super("The network has no payment with this reference.");
    }
}

package com.novicebank.clearing.service;

public class NetworkUnavailableException extends RuntimeException {

    public NetworkUnavailableException() {
        super("The clearing network is temporarily unavailable.");
    }
}

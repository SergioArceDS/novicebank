package com.novicebank.clearing.service;

public class ResponseLostException extends RuntimeException {

    public ResponseLostException() {
        super("The network did not answer in time.");
    }
}

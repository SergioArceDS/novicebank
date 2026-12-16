package com.novicebank.account.application.exception;

public class AccountNumberUnavailableException extends RuntimeException {

    public AccountNumberUnavailableException(int attempts) {
        super("Could not generate a unique account number after " + attempts + " attempts.");
    }
}

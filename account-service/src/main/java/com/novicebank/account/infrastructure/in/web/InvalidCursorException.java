package com.novicebank.account.infrastructure.in.web;

public class InvalidCursorException extends RuntimeException {

    InvalidCursorException() {
        super("is not a valid cursor");
    }
}

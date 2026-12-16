package com.novicebank.account.application.port.out;

public record StoredIdempotentResult<T>(String requestHash, T result) {
}

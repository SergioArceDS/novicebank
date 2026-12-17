package com.novicebank.transfer.application.port.out;

public record StoredIdempotentResult<T>(String requestHash, T result) {
}

package com.novicebank.transfer.infrastructure.in.web;

import org.springframework.http.ResponseEntity;

public final class ApiHeaders {

    public static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    public static final String IDEMPOTENT_REPLAYED = "Idempotent-Replayed";

    private ApiHeaders() {
    }

    static ResponseEntity.BodyBuilder markReplayed(ResponseEntity.BodyBuilder response, boolean replayed) {
        return replayed ? response.header(IDEMPOTENT_REPLAYED, "true") : response;
    }
}

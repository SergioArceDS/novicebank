package com.novicebank.transfer.infrastructure.out.http;

import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.UUID;

@Component
class ClearingNetworkClient {

    static final String CIRCUIT_BREAKER = "clearingNetwork";
    static final String BULKHEAD = "clearingNetwork";
    static final String SUBMIT_RETRY = "clearingNetworkSubmit";
    static final String PAYMENTS_PATH = "/payments";

    private final RestClient submitClient;
    private final RestClient queryClient;

    ClearingNetworkClient(@Qualifier("clearingNetworkSubmitRestClient") RestClient submitClient,
                          @Qualifier("clearingNetworkQueryRestClient") RestClient queryClient) {
        this.submitClient = submitClient;
        this.queryClient = queryClient;
    }

    @CircuitBreaker(name = CIRCUIT_BREAKER)
    @Retry(name = SUBMIT_RETRY)
    @Bulkhead(name = BULKHEAD)
    public @Nullable NetworkPaymentResponse submit(NetworkPaymentRequest request) {
        return submitClient.post()
                .uri(PAYMENTS_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(NetworkPaymentResponse.class);
    }

    @CircuitBreaker(name = CIRCUIT_BREAKER)
    @Bulkhead(name = BULKHEAD)
    public @Nullable NetworkPaymentResponse query(UUID reference) {
        return queryClient.get()
                .uri(PAYMENTS_PATH + "/{reference}", reference)
                .retrieve()
                .body(NetworkPaymentResponse.class);
    }
}

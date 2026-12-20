package com.novicebank.transfer.application.port.in;

public record NetworkConcurrency(int maxDispatchesInFlight, int maxQueriesInFlight) {

    public NetworkConcurrency {
        if (maxDispatchesInFlight <= 0 || maxQueriesInFlight <= 0) {
            throw new IllegalArgumentException("Network calls in flight must be positive");
        }
    }
}

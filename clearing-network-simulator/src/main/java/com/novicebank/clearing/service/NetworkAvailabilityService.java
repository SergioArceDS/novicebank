package com.novicebank.clearing.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class NetworkAvailabilityService {

    private static final Logger log = LoggerFactory.getLogger(NetworkAvailabilityService.class);

    private final AtomicBoolean outage = new AtomicBoolean();

    public boolean isOutageActive() {
        return outage.get();
    }

    public boolean setOutage(boolean active) {
        if (outage.getAndSet(active) != active) {
            log.warn("Simulated network outage {}", active ? "started" : "ended");
        }
        return active;
    }

    void requireAvailable() {
        if (outage.get()) {
            throw new NetworkUnavailableException();
        }
    }
}

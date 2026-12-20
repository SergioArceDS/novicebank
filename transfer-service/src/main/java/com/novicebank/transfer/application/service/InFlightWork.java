package com.novicebank.transfer.application.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.Semaphore;
import java.util.function.Consumer;
import java.util.function.Function;

final class InFlightWork {

    private static final Logger log = LoggerFactory.getLogger(InFlightWork.class);

    private final Semaphore slots;
    private final Thread.Builder threads;

    InFlightWork(String name, int maxInFlight) {
        this.slots = new Semaphore(maxInFlight);
        this.threads = Thread.ofVirtual().name(name + "-", 0);
    }

    int freeSlots() {
        return slots.availablePermits();
    }

    <T> void start(T item, Function<T, Object> describe, Consumer<T> action) {
        slots.acquireUninterruptibly();
        try {
            threads.start(() -> {
                try {
                    action.accept(item);
                } catch (RuntimeException e) {
                    log.warn("Could not process {}; it will be claimed again when its lease expires",
                            describe.apply(item), e);
                } finally {
                    slots.release();
                }
            });
        } catch (RuntimeException e) {
            slots.release();
            throw e;
        }
    }
}

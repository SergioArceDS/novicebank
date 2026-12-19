package com.novicebank.transfer.application.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;

final class ConcurrentBatch {

    private static final Logger log = LoggerFactory.getLogger(ConcurrentBatch.class);

    private ConcurrentBatch() {
    }

    static <T> void forEach(List<T> items, Function<T, Object> describe, Consumer<T> action) {
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (T item : items) {
                executor.execute(() -> {
                    try {
                        action.accept(item);
                    } catch (RuntimeException e) {
                        log.warn("Could not process {}; it will be claimed again when its lease expires",
                                describe.apply(item), e);
                    }
                });
            }
        }
    }
}

package com.novicebank.transfer.api.support;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

public final class MutableClock extends Clock {

    private static final Instant START = Instant.parse("2026-12-14T10:00:00Z");

    private final AtomicReference<Instant> current = new AtomicReference<>(START);

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        if (!ZoneOffset.UTC.equals(zone)) {
            throw new UnsupportedOperationException("The test clock only supports UTC");
        }
        return this;
    }

    @Override
    public Instant instant() {
        return current.getAndUpdate(instant -> instant.plusMillis(1));
    }

    public void advance(Duration duration) {
        current.updateAndGet(instant -> instant.plus(duration));
    }

    public Instant peek() {
        return current.get();
    }
}

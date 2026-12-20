package com.novicebank.notification.client;

import com.novicebank.notification.notice.Recipient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

final class AddressCache {

    static final int PRUNE_THRESHOLD = 10_000;

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final Duration timeToLive;
    private final Clock clock;

    AddressCache(Duration timeToLive, Clock clock) {
        this.timeToLive = timeToLive;
        this.clock = clock;
    }

    Optional<Recipient> get(String recipientId) {
        Entry entry = entries.get(recipientId);
        if (entry == null) {
            return Optional.empty();
        }
        if (entry.isExpired(clock.instant())) {
            entries.remove(recipientId, entry);
            return Optional.empty();
        }
        return Optional.of(entry.recipient());
    }

    void put(String recipientId, Recipient recipient) {
        Instant now = clock.instant();
        if (entries.size() >= PRUNE_THRESHOLD) {
            entries.values().removeIf(entry -> entry.isExpired(now));
        }
        entries.put(recipientId, new Entry(recipient, now.plus(timeToLive)));
    }

    int size() {
        return entries.size();
    }

    private record Entry(Recipient recipient, Instant expiresAt) {

        boolean isExpired(Instant now) {
            return !now.isBefore(expiresAt);
        }
    }
}

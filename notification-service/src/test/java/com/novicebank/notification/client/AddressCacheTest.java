package com.novicebank.notification.client;

import com.novicebank.notification.notice.Recipient;
import com.novicebank.notification.support.MutableClock;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class AddressCacheTest {

    private final MutableClock clock = new MutableClock();
    private final AddressCache cache = new AddressCache(Duration.ofMinutes(10), clock);

    @Test
    void keepsEntriesForTheirTimeToLive() {
        Recipient alice = new Recipient.Reachable("alice@novicebank.test");
        cache.put("alice", alice);

        clock.advance(Duration.ofMinutes(9));
        assertThat(cache.get("alice")).contains(alice);

        clock.advance(Duration.ofMinutes(1));
        assertThat(cache.get("alice")).isEmpty();
        assertThat(cache.size()).isZero();
    }

    @Test
    void prunesExpiredEntriesOnceItGrowsLarge() {
        for (int i = 0; i < AddressCache.PRUNE_THRESHOLD; i++) {
            cache.put("customer-" + i, new Recipient.Unreachable(Recipient.Reason.NOT_FOUND));
        }
        clock.advance(Duration.ofMinutes(11));

        cache.put("bob", new Recipient.Reachable("bob@novicebank.test"));

        assertThat(cache.size()).isEqualTo(1);
    }

    @Test
    void neverPrintsTheAddress() {
        assertThat(new Recipient.Reachable("alice@novicebank.test").toString()).doesNotContain("alice");
    }
}

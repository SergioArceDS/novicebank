package com.novicebank.transfer.application.service;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class InFlightWorkTest {

    @Test
    void returnsWithoutWaitingForTheWorkToFinish() {
        InFlightWork work = new InFlightWork("test", 2);
        CountDownLatch release = new CountDownLatch(1);

        work.start("slow", item -> item, item -> awaitQuietly(release));

        assertThat(work.freeSlots()).isEqualTo(1);
        release.countDown();
        await().atMost(Duration.ofSeconds(5)).until(() -> work.freeSlots() == 2);
    }

    @Test
    void neverRunsMoreItemsAtOnceThanItsLimit() throws InterruptedException {
        InFlightWork work = new InFlightWork("test", 3);
        AtomicInteger running = new AtomicInteger();
        AtomicInteger peak = new AtomicInteger();
        CountDownLatch done = new CountDownLatch(20);

        for (int i = 0; i < 20; i++) {
            work.start(i, item -> item, item -> {
                peak.accumulateAndGet(running.incrementAndGet(), Math::max);
                sleepQuietly();
                running.decrementAndGet();
                done.countDown();
            });
        }

        assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();
        assertThat(peak.get()).isLessThanOrEqualTo(3);
    }

    @Test
    void freesTheSlotWhenTheWorkFails() {
        InFlightWork work = new InFlightWork("test", 1);

        work.start("failing", item -> item, item -> {
            throw new IllegalStateException("network down");
        });

        await().atMost(Duration.ofSeconds(5)).until(() -> work.freeSlots() == 1);
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void sleepQuietly() {
        try {
            Thread.sleep(20);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

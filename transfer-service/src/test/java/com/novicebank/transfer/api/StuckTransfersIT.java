package com.novicebank.transfer.api;

import com.novicebank.transfer.api.support.ApiIntegrationTest;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@ExtendWith(OutputCaptureExtension.class)
class StuckTransfersIT extends ApiIntegrationTest {

    private static final Duration STUCK_AFTER = Duration.ofMinutes(5);

    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    void rf05_10_reportsTransfersPendingForMoreThanFiveMinutes(CapturedOutput output) {
        UUID old = createTransfer(newCustomer(), UUID.randomUUID(), "10.00");
        clock.advance(STUCK_AFTER.plusMinutes(1));
        UUID fresh = createTransfer(newCustomer(), UUID.randomUUID(), "10.00");

        long stuck = jdbc.sql("SELECT count(*) FROM transfer WHERE status = 'PENDING' AND created_at < :threshold")
                .param("threshold", OffsetDateTime.ofInstant(clock.peek().minus(STUCK_AFTER), ZoneOffset.UTC))
                .query(Long.class).single();
        long freshCounted = jdbc.sql("SELECT count(*) FROM transfer WHERE id = :id AND created_at < :threshold")
                .param("id", fresh)
                .param("threshold", OffsetDateTime.ofInstant(clock.peek().minus(STUCK_AFTER), ZoneOffset.UTC))
                .query(Long.class).single();

        assertThat(stuck).isPositive();
        assertThat(freshCounted).isZero();
        assertThat(statusOf(old)).isEqualTo("PENDING");
        await().atMost(TIMEOUT).untilAsserted(() -> {
            assertThat(meterRegistry.get("transfers.stuck").gauge().value()).isEqualTo((double) stuck);
            assertThat(output.getOut()).contains(stuck + " transfers have been PENDING for more than PT5M");
        });
    }
}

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

        long stuck = stuckIn("PENDING");

        assertThat(stuck).isPositive();
        assertThat(isStuck(fresh)).isFalse();
        assertThat(statusOf(old)).isEqualTo("PENDING");
        await().atMost(TIMEOUT).untilAsserted(() -> {
            assertThat(gauge("PENDING")).isEqualTo((double) stuck);
            assertThat(output.getOut()).contains(stuck + " transfers have been PENDING for more than PT5M");
        });
    }

    @Test
    void rf07_14_measuresTheTimeInTheCurrentStatusWithTheStatusAsATag(CapturedOutput output) {
        UUID reserved = createInterbankTransfer(newCustomer(), UUID.randomUUID(), "10.00");
        forceStatus(reserved, "FUNDS_RESERVED", null);
        UUID unconfirmed = createInterbankTransfer(newCustomer(), UUID.randomUUID(), "10.00");
        forceStatus(unconfirmed, "CONFIRMATION_UNKNOWN", null);
        clock.advance(STUCK_AFTER.plusMinutes(1));

        long stuck = stuckIn("FUNDS_RESERVED");

        assertThat(stuck).isPositive();
        assertThat(isStuck(unconfirmed)).isTrue();
        await().atMost(TIMEOUT).untilAsserted(() -> {
            assertThat(gauge("FUNDS_RESERVED")).isEqualTo((double) stuck);
            assertThat(output.getOut())
                    .contains("ALERT: " + stuck + " transfers have been FUNDS_RESERVED for more than PT5M")
                    .doesNotContain("have been CONFIRMATION_UNKNOWN");
        });
        assertThat(meterRegistry.find("transfers.stuck").tag("status", "CONFIRMATION_UNKNOWN").gauge()).isNull();
        assertThat(meterRegistry.find("transfers.stuck").tag("status", "MANUAL_REVIEW").gauge()).isNull();
    }

    private double gauge(String status) {
        return meterRegistry.get("transfers.stuck").tag("status", status).gauge().value();
    }

    private long stuckIn(String status) {
        return jdbc.sql("SELECT count(*) FROM transfer WHERE status = :status AND status_changed_at < :threshold")
                .param("status", status)
                .param("threshold", threshold())
                .query(Long.class).single();
    }

    private boolean isStuck(UUID id) {
        return jdbc.sql("SELECT status_changed_at < :threshold FROM transfer WHERE id = :id")
                .param("id", id)
                .param("threshold", threshold())
                .query(Boolean.class).single();
    }

    private OffsetDateTime threshold() {
        return OffsetDateTime.ofInstant(clock.peek().minus(STUCK_AFTER), ZoneOffset.UTC);
    }
}

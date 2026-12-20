package com.novicebank.transfer.api;

import com.novicebank.transfer.api.support.ApiIntegrationTest;
import com.novicebank.transfer.api.support.ClearingNetworkStub;
import com.novicebank.transfer.api.support.MessageContracts;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.novicebank.transfer.api.support.ClearingNetworkStub.accepted;
import static com.novicebank.transfer.api.support.ClearingNetworkStub.after;
import static com.novicebank.transfer.api.support.ClearingNetworkStub.processing;
import static com.novicebank.transfer.api.support.ClearingNetworkStub.rejected;
import static com.novicebank.transfer.api.support.ClearingNetworkStub.status;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@ExtendWith(OutputCaptureExtension.class)
class ReconciliationIT extends ApiIntegrationTest {

    private static final Duration FIRST_QUERY_DELAY = Duration.ofSeconds(5);
    private static final Duration RECONCILIATION_WINDOW = Duration.ofMinutes(15);

    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    void ca08_1_capturesTheFundsWhenTheNetworkConfirmsAPaymentWhoseAnswerWasLost() {
        UUID id = unconfirmedTransfer(after(Duration.ofMillis(1500), accepted()));
        network.onQuery(id, accepted());

        clock.advance(FIRST_QUERY_DELAY);

        awaitStatus(id, "CAPTURING");
        assertThat(network.submissions(id)).isEqualTo(1);
        assertThat(network.queries(id)).isEqualTo(1);
        assertThat(commandTypes(id)).containsExactly("ReserveFunds", "CaptureFunds");
        assertThat(hasPaymentInstruction(id)).isFalse();
        Map<String, Object> columns = networkColumns(id);
        assertThat(columns.get("network_queries")).isEqualTo(1);
        assertThat(columns.get("last_network_answer")).isEqualTo("ACCEPTED");
        assertThat(columns.get("last_network_query_at")).isNotNull();
        assertThat(columns.get("next_network_attempt_at")).isNull();
    }

    @Test
    void ca08_2_resendsTheSamePaymentWhenTheNetworkNeverReceivedIt() {
        UUID id = unconfirmedTransfer(after(Duration.ofMillis(1500), status(504)), accepted());

        clock.advance(FIRST_QUERY_DELAY);

        awaitStatus(id, "CAPTURING");
        List<ClearingNetworkStub.Delivery> submissions = network.deliveries(id).stream()
                .filter(delivery -> delivery.method().equals("POST")).toList();
        assertThat(submissions).hasSize(2);
        assertThat(submissions.get(1).body()).isEqualTo(submissions.getFirst().body());
        assertThat(network.queries(id)).isEqualTo(1);
        assertThat(networkColumns(id).get("last_network_answer")).isEqualTo("RESENT_ACCEPTED");
        String traceId = traceIdOfCommand(id, "ReserveFunds");
        assertThat(network.deliveries(id)).allSatisfy(delivery -> assertThat(traceIdOf(delivery.traceparent()))
                .isEqualTo(traceId));
        assertThat(traceIdOfCommand(id, "CaptureFunds")).isEqualTo(traceId);
    }

    @Test
    void rf08_5_keepsReconcilingWhenTheResentPaymentGetsNoAnswerEither() {
        UUID id = unconfirmedTransfer(processing(), after(Duration.ofMillis(1500), accepted()));

        clock.advance(FIRST_QUERY_DELAY);

        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(networkColumns(id).get("network_queries"))
                .isEqualTo(1));
        assertThat(statusOf(id)).isEqualTo("CONFIRMATION_UNKNOWN");
        assertThat(network.submissions(id)).isEqualTo(2);
        assertThat(networkColumns(id).get("last_network_answer")).isEqualTo("RESENT_NO_ANSWER");
        assertThat(hasPaymentInstruction(id)).isTrue();
    }

    @Test
    void ca08_3_releasesTheFundsWhenTheNetworkRejectedThePayment() {
        UUID id = unconfirmedTransfer(processing());
        network.onQuery(id, rejected("ACCOUNT_NOT_FOUND"));

        clock.advance(FIRST_QUERY_DELAY);

        awaitStatus(id, "RELEASING");
        assertThat(jdbc.sql("SELECT rejection_reason FROM transfer WHERE id = :id").param("id", id)
                .query(String.class).single()).isEqualTo("BENEFICIARY_ACCOUNT_NOT_FOUND");
        assertThat(commandTypes(id)).containsExactly("ReserveFunds", "ReleaseFunds");
        assertThat(hasPaymentInstruction(id)).isFalse();
    }

    @Test
    void ca08_4_backsOffUpToTwoMinutesWhileTheNetworkDoesNotAnswer() {
        UUID id = unconfirmedTransfer(processing());
        network.onQuery(id, status(503));
        long[] expectedSeconds = {5, 10, 20, 40, 80, 120, 120};

        for (int query = 1; query <= expectedSeconds.length; query++) {
            moveClockTo(instant(networkColumns(id).get("next_network_attempt_at")));
            int expectedQueries = query;
            await().atMost(TIMEOUT).untilAsserted(() -> assertThat(networkColumns(id).get("network_queries"))
                    .isEqualTo(expectedQueries));

            Map<String, Object> columns = networkColumns(id);
            Duration interval = Duration.between(instant(columns.get("last_network_query_at")),
                    instant(columns.get("next_network_attempt_at")));
            Duration expected = Duration.ofSeconds(expectedSeconds[query - 1]);
            assertThat(interval).as("interval after query %d", query)
                    .isLessThanOrEqualTo(expected)
                    .isGreaterThanOrEqualTo(expected.multipliedBy(4).dividedBy(5));
        }
        assertThat(statusOf(id)).isEqualTo("CONFIRMATION_UNKNOWN");
        assertThat(commandTypes(id)).containsExactly("ReserveFunds");
        assertThat(hasPaymentInstruction(id)).isTrue();
    }

    @Test
    void ca08_5_escalatesToManualReviewWhenTheDeadlineExpiresWithoutADefinitiveAnswer(CapturedOutput output) {
        UUID id = unconfirmedTransfer(processing());
        network.onQuery(id, processing());
        double escalatedBefore = manualReviewCount();

        clock.advance(RECONCILIATION_WINDOW);

        awaitStatus(id, "MANUAL_REVIEW");
        assertThat(manualReviewCount()).isGreaterThanOrEqualTo(escalatedBefore + 1);
        assertThat(output.getOut()).contains("ALERT: transfer " + id + " reached its reconciliation deadline");
        assertThat(commandTypes(id)).containsExactly("ReserveFunds");
        assertThat(eventTypes(id)).containsExactly("TransferUnderReview");
        String underReview = command(id, "TransferUnderReview");
        MessageContracts.assertConforms(underReview);
        assertThat(Instant.parse(json(underReview).get("payload").get("manualReviewSince").asString())
                .truncatedTo(ChronoUnit.MICROS)).isEqualTo(instant(networkColumns(id).get("status_changed_at")));
        assertThat(hasPaymentInstruction(id)).isTrue();
        Map<String, Object> columns = networkColumns(id);
        assertThat(columns.get("next_network_attempt_at")).isNull();
        assertThat(columns.get("last_network_answer")).isEqualTo("PROCESSING");
    }

    @Test
    void ca08_6_resumesAnAbandonedReconciliationWithTheOriginalDeadline() {
        UUID id = unconfirmedTransfer(processing());
        Instant deadline = instant(networkColumns(id).get("reconciliation_deadline"));
        jdbc.sql("UPDATE transfer SET next_network_attempt_at = :leaseUntil WHERE id = :id")
                .param("leaseUntil", OffsetDateTime.ofInstant(clock.peek().plusSeconds(30), ZoneOffset.UTC))
                .param("id", id)
                .update();
        network.onQuery(id, accepted());

        clock.advance(Duration.ofSeconds(31));

        awaitStatus(id, "CAPTURING");
        assertThat(instant(networkColumns(id).get("reconciliation_deadline"))).isEqualTo(deadline);
        assertThat(network.queries(id)).isEqualTo(1);
    }

    private UUID unconfirmedTransfer(ClearingNetworkStub.Reply... submitReplies) {
        UUID id = reservedInterbankTransfer(submitReplies);
        awaitStatus(id, "CONFIRMATION_UNKNOWN");
        Instant unknownSince = instant(networkColumns(id).get("status_changed_at"));
        assertThat(instant(networkColumns(id).get("reconciliation_deadline")))
                .isEqualTo(unknownSince.plus(RECONCILIATION_WINDOW));
        return id;
    }

    private void moveClockTo(Instant target) {
        Duration gap = Duration.between(clock.peek(), target);
        if (!gap.isNegative()) {
            clock.advance(gap);
        }
    }

    private double manualReviewCount() {
        return meterRegistry.get("transfers.manual_review").counter().count();
    }

    private Map<String, Object> networkColumns(UUID id) {
        return jdbc.sql("""
                        SELECT status_changed_at, next_network_attempt_at, reconciliation_deadline, network_queries,
                               last_network_query_at, last_network_answer
                        FROM transfer WHERE id = :id
                        """)
                .param("id", id).query().singleRow();
    }

    private static Instant instant(Object timestamp) {
        return timestamp == null ? Instant.MIN : ((Timestamp) timestamp).toInstant();
    }
}

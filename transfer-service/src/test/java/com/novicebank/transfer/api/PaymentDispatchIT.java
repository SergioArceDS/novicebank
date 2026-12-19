package com.novicebank.transfer.api;

import com.novicebank.transfer.api.support.ApiIntegrationTest;
import com.novicebank.transfer.api.support.ClearingNetworkStub;
import com.novicebank.transfer.api.support.MessageContracts;
import com.novicebank.transfer.api.support.TestInfrastructure;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.novicebank.transfer.api.support.ClearingNetworkStub.accepted;
import static com.novicebank.transfer.api.support.ClearingNetworkStub.after;
import static com.novicebank.transfer.api.support.ClearingNetworkStub.processing;
import static com.novicebank.transfer.api.support.ClearingNetworkStub.rejected;
import static com.novicebank.transfer.api.support.ClearingNetworkStub.status;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@ExtendWith(OutputCaptureExtension.class)
class PaymentDispatchIT extends ApiIntegrationTest {

    private static final Duration BEYOND_SUBMIT_TIMEOUT = Duration.ofMillis(1500);

    @Test
    void ca07_1_sendsThePaymentWithTheTransferIdAsReferenceAndCapturesTheFundsWhenAccepted(CapturedOutput output) {
        Consumer<String, String> commands = subscribedTo(TestInfrastructure.LEDGER_COMMANDS);
        UUID id = reservedInterbankTransfer();

        awaitStatus(id, "CAPTURING");

        assertThat(network.submissions(id)).isEqualTo(1);
        JsonNode payment = json(network.deliveries(id).getFirst().body());
        assertThat(payment.get("reference").asString()).isEqualTo(id.toString());
        assertThat(payment.get("originBankCode").asString()).isEqualTo("NOVBNK01");
        assertThat(payment.get("beneficiaryBankCode").asString()).isEqualTo(BANK_CODE);
        assertThat(payment.get("beneficiaryAccountNumber").asString()).isEqualTo(EXTERNAL_DESTINATION);
        assertThat(payment.get("amount").asString()).isEqualTo("150.00");
        assertThat(payment.get("currency").asString()).isEqualTo("USD");

        ConsumerRecord<String, String> capture = awaitRecord(commands, id.toString(), "CaptureFunds");
        MessageContracts.assertConforms(capture.value());
        JsonNode payload = json(capture.value()).get("payload");
        assertThat(payload.get("transferId").asString()).isEqualTo(id.toString());
        assertThat(payload.get("counterpartyBankCode").asString()).isEqualTo(BANK_CODE);
        assertThat(payload.get("counterpartyAccountNumberMasked").asString()).isEqualTo(MASKED_EXTERNAL_DESTINATION);
        assertThat(capture.value()).doesNotContain(EXTERNAL_DESTINATION);
        assertThat(hasPaymentInstruction(id)).isFalse();
        assertThat(networkColumns(id).get("next_network_attempt_at")).isNull();

        sendLedgerEvent(fundsCapturedEvent(UUID.randomUUID(), id));
        awaitStatus(id, "COMPLETED");
        assertThat(commandTypes(id)).containsExactly("ReserveFunds", "CaptureFunds");
        assertThat(output.getOut())
                .contains("Transfer " + id + " is now CAPTURING after the network answered ACCEPTED")
                .doesNotContain(EXTERNAL_DESTINATION);
    }

    @Test
    void keepsTheWholeSagaInTheTraceOfTheOriginalRequest() {
        UUID id = reservedInterbankTransfer();

        awaitStatus(id, "CAPTURING");

        String traceId = traceIdOfCommand(id, "ReserveFunds");
        assertThat(traceIdOf(network.deliveries(id).getFirst().traceparent())).isEqualTo(traceId);
        assertThat(traceIdOfCommand(id, "CaptureFunds")).isEqualTo(traceId);
    }

    @ParameterizedTest
    @CsvSource({"ACCOUNT_NOT_FOUND, BENEFICIARY_ACCOUNT_NOT_FOUND", "UNKNOWN_BANK, BENEFICIARY_BANK_REJECTED"})
    void ca07_3_releasesTheFundsWithTheTranslatedReasonWhenTheNetworkRejects(String networkReason,
                                                                             String rejectionReason) {
        UUID id = reservedInterbankTransfer(rejected(networkReason));

        awaitStatus(id, "RELEASING");

        assertThat(rejectionReasonOf(id)).isEqualTo(rejectionReason);
        assertThat(commandTypes(id)).containsExactly("ReserveFunds", "ReleaseFunds");
        MessageContracts.assertConforms(command(id, "ReleaseFunds"));
        assertThat(hasPaymentInstruction(id)).isFalse();

        sendLedgerEvent(fundsReleasedEvent(UUID.randomUUID(), id));
        awaitStatus(id, "REJECTED");
        assertThat(rejectionReasonOf(id)).isEqualTo(rejectionReason);
    }

    @Test
    void ca07_5_keepsTheHoldAndWaitsForTheReconciliationWhenTheNetworkDoesNotAnswerInTime() {
        UUID id = reservedInterbankTransfer(after(BEYOND_SUBMIT_TIMEOUT, accepted()));

        awaitStatus(id, "CONFIRMATION_UNKNOWN");

        Map<String, Object> columns = networkColumns(id);
        Instant unknownSince = instant(columns.get("status_changed_at"));
        assertThat(instant(columns.get("next_network_attempt_at"))).isEqualTo(unknownSince.plusSeconds(5));
        assertThat(instant(columns.get("reconciliation_deadline")))
                .isEqualTo(unknownSince.plus(Duration.ofMinutes(15)));
        assertThat(network.submissions(id)).isEqualTo(1);
        assertThat(commandTypes(id)).containsExactly("ReserveFunds");
        assertThat(hasPaymentInstruction(id)).isTrue();
    }

    @Test
    void rf07_11_treatsAPaymentStillProcessingAsAnUnknownAnswer() {
        UUID id = reservedInterbankTransfer(processing());

        awaitStatus(id, "CONFIRMATION_UNKNOWN");

        assertThat(network.submissions(id)).isEqualTo(1);
        assertThat(commandTypes(id)).containsExactly("ReserveFunds");
    }

    @Test
    void rf07_12_retriesAnUnavailableNetworkWithTheSameReference() {
        UUID id = reservedInterbankTransfer(status(503), status(502), accepted());

        awaitStatus(id, "CAPTURING");

        List<ClearingNetworkStub.Delivery> deliveries = network.deliveries(id);
        assertThat(deliveries).hasSize(3);
        assertThat(deliveries).extracting(ClearingNetworkStub.Delivery::body)
                .containsOnly(deliveries.getFirst().body());
    }

    @Test
    void ca07_6_keepsTheTransfersReservedWhileTheNetworkIsDownAndSendsThemWhenItComesBack() {
        List<UUID> ids = IntStream.range(0, 5).mapToObj(i -> reservedInterbankTransfer(status(503))).toList();
        CircuitBreaker circuit = circuitBreakers.circuitBreaker(CLEARING_NETWORK_CIRCUIT);

        await().atMost(TIMEOUT).untilAsserted(() -> {
            assertThat(circuit.getState()).isEqualTo(CircuitBreaker.State.OPEN);
            ids.forEach(id -> assertThat(instant(networkColumns(id).get("next_network_attempt_at")))
                    .isAfter(clock.peek()));
        });
        ids.forEach(id -> {
            assertThat(statusOf(id)).isEqualTo("FUNDS_RESERVED");
            assertThat(network.submissions(id)).isIn(0L, 3L);
            assertThat(commandTypes(id)).containsExactly("ReserveFunds");
        });
        assertThat(ids).anySatisfy(id -> assertThat(network.submissions(id)).isEqualTo(3));

        ids.forEach(id -> network.onSubmit(id, accepted()));
        circuit.transitionToClosedState();
        clock.advance(Duration.ofSeconds(10));

        ids.forEach(id -> awaitStatus(id, "CAPTURING"));
        ids.forEach(id -> assertThat(commandTypes(id)).containsExactly("ReserveFunds", "CaptureFunds"));
    }

    @Test
    void ca07_7_sendsATransferWhoseClaimWasAbandonedOnceItsLeaseExpires() {
        UUID id = createInterbankTransfer(newCustomer(), UUID.randomUUID(), "150.00");
        forceStatus(id, "FUNDS_RESERVED", null);
        Instant leaseUntil = clock.peek().plusSeconds(30);
        jdbc.sql("UPDATE transfer SET next_network_attempt_at = :leaseUntil WHERE id = :id")
                .param("leaseUntil", OffsetDateTime.ofInstant(leaseUntil, ZoneOffset.UTC))
                .param("id", id)
                .update();

        await().during(Duration.ofMillis(500)).atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(network.submissions(id)).isZero());
        clock.advance(Duration.ofSeconds(31));

        awaitStatus(id, "CAPTURING");
        assertThat(network.submissions(id)).isEqualTo(1);
    }

    private String rejectionReasonOf(UUID id) {
        return jdbc.sql("SELECT rejection_reason FROM transfer WHERE id = :id").param("id", id)
                .query(String.class).single();
    }

    private Map<String, Object> networkColumns(UUID id) {
        return jdbc.sql("""
                        SELECT status_changed_at, next_network_attempt_at, reconciliation_deadline
                        FROM transfer WHERE id = :id
                        """)
                .param("id", id).query().singleRow();
    }

    private static Instant instant(Object timestamp) {
        return timestamp == null ? Instant.MIN : ((Timestamp) timestamp).toInstant();
    }
}

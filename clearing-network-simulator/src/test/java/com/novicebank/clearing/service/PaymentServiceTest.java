package com.novicebank.clearing.service;

import com.novicebank.clearing.repository.PaymentRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-20T10:15:01Z");
    private static final Duration LOST_RESPONSE_DELAY = Duration.ofSeconds(5);
    private static final String ACME = "ACMEBK01";

    private final PaymentRepository repository = new PaymentRepository();
    private final NetworkAvailabilityService availability = new NetworkAvailabilityService();
    private final List<Duration> pauses = new CopyOnWriteArrayList<>();
    private double nextRoll = 0.99;

    private final PaymentService service = new PaymentService(repository, availability,
            new FaultPolicy(Set.of("NOVBNK01", ACME), LOST_RESPONSE_DELAY, 0.1, 0.1, 0.1, Duration.ofSeconds(2)),
            () -> nextRoll, pauses::add, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void acceptsAPaymentToAnOrdinaryAccount() {
        Payment payment = service.submit(instruction("40021937"));

        assertThat(payment.status()).isEqualTo(PaymentStatus.ACCEPTED);
        assertThat(payment.processedAt()).isEqualTo(NOW);
        assertThat(pauses).isEmpty();
    }

    @Test
    void rejectsAccountsEndingIn9001() {
        Payment payment = service.submit(instruction("40029001"));

        assertThat(payment.status()).isEqualTo(PaymentStatus.REJECTED);
        assertThat(payment.reason()).isEqualTo(RejectionReason.ACCOUNT_NOT_FOUND);
    }

    @Test
    void processesAccountsEndingIn9002ButAnswersAfterTheClientGivesUp() {
        PaymentInstruction instruction = instruction("40029002");

        Payment payment = service.submit(instruction);

        assertThat(payment.status()).isEqualTo(PaymentStatus.ACCEPTED);
        assertThat(pauses).containsExactly(LOST_RESPONSE_DELAY);
        assertThat(service.find(instruction.reference()).status()).isEqualTo(PaymentStatus.ACCEPTED);
    }

    @Test
    void dropsTheFirstDeliveryOfAccountsEndingIn9003AndAcceptsTheNextOne() {
        PaymentInstruction instruction = instruction("40029003");

        assertThatThrownBy(() -> service.submit(instruction)).isInstanceOf(ResponseLostException.class);
        assertThatThrownBy(() -> service.find(instruction.reference()))
                .isInstanceOf(PaymentNotFoundException.class);

        assertThat(service.submit(instruction).status()).isEqualTo(PaymentStatus.ACCEPTED);
        assertThat(service.inspect(instruction.reference()).deliveries()).isEqualTo(2);
    }

    @Test
    void keepsAccountsEndingIn9004ProcessingForever() {
        PaymentInstruction instruction = instruction("40029004");

        assertThat(service.submit(instruction).status()).isEqualTo(PaymentStatus.PROCESSING);
        assertThat(service.find(instruction.reference()).status()).isEqualTo(PaymentStatus.PROCESSING);
    }

    @Test
    void refusesAccountsEndingIn9005WithoutProcessingThem() {
        PaymentInstruction instruction = instruction("40029005");

        assertThatThrownBy(() -> service.submit(instruction)).isInstanceOf(NetworkUnavailableException.class);
        assertThatThrownBy(() -> service.find(instruction.reference()))
                .isInstanceOf(PaymentNotFoundException.class);
    }

    @Test
    void rejectsPaymentsToBanksOutsideTheNetwork() {
        PaymentInstruction instruction = new PaymentInstruction(UUID.randomUUID(), "NOVBNK01", "ZZZZZZ99",
                "40021937", new BigDecimal("250.00"), "USD");

        Payment payment = service.submit(instruction);

        assertThat(payment.status()).isEqualTo(PaymentStatus.REJECTED);
        assertThat(payment.reason()).isEqualTo(RejectionReason.UNKNOWN_BANK);
    }

    @Test
    void returnsTheStoredResultWhenTheSamePaymentArrivesAgain() {
        PaymentInstruction instruction = instruction("40021937");
        Payment first = service.submit(instruction);
        nextRoll = 0.05;

        Payment second = service.submit(new PaymentInstruction(instruction.reference(), "NOVBNK01", ACME,
                "40021937", new BigDecimal("250.0"), "USD"));

        assertThat(second).isEqualTo(first);
        assertThat(service.inspect(instruction.reference()).deliveries()).isEqualTo(2);
    }

    @Test
    void refusesAReusedReferenceWithDifferentContent() {
        PaymentInstruction instruction = instruction("40021937");
        service.submit(instruction);

        PaymentInstruction changed = new PaymentInstruction(instruction.reference(), "NOVBNK01", ACME,
                "40021937", new BigDecimal("251.00"), "USD");

        assertThatThrownBy(() -> service.submit(changed)).isInstanceOf(ReferenceConflictException.class);
        assertThat(service.find(instruction.reference()).instruction().amount()).isEqualByComparingTo("250.00");
    }

    @Test
    void appliesRandomFaultsOnlyToOrdinaryAccounts() {
        nextRoll = 0.05;
        assertThatThrownBy(() -> service.submit(instruction("40021937")))
                .isInstanceOf(NetworkUnavailableException.class);

        nextRoll = 0.15;
        Payment lost = service.submit(instruction("40021937"));
        assertThat(lost.status()).isEqualTo(PaymentStatus.ACCEPTED);
        assertThat(pauses).containsExactly(LOST_RESPONSE_DELAY);

        nextRoll = 0.25;
        assertThat(service.submit(instruction("40021937")).status()).isEqualTo(PaymentStatus.ACCEPTED);
        assertThat(pauses).containsExactly(LOST_RESPONSE_DELAY, Duration.ofMillis(500));

        nextRoll = 0.05;
        assertThat(service.submit(instruction("40029001")).status()).isEqualTo(PaymentStatus.REJECTED);
    }

    @Test
    void refusesEverythingDuringAnOutage() {
        PaymentInstruction instruction = instruction("40021937");
        service.submit(instruction);
        availability.setOutage(true);

        assertThatThrownBy(() -> service.submit(instruction("40021937")))
                .isInstanceOf(NetworkUnavailableException.class);
        assertThatThrownBy(() -> service.find(instruction.reference()))
                .isInstanceOf(NetworkUnavailableException.class);

        availability.setOutage(false);
        assertThat(service.find(instruction.reference()).status()).isEqualTo(PaymentStatus.ACCEPTED);
    }

    @Test
    void settlesAProcessingPaymentOnlyOnce() {
        PaymentInstruction instruction = instruction("40029004");
        service.submit(instruction);

        Payment settled = service.settle(instruction.reference(), PaymentStatus.ACCEPTED, null);

        assertThat(settled.status()).isEqualTo(PaymentStatus.ACCEPTED);
        assertThat(service.find(instruction.reference())).isEqualTo(settled);
        assertThatThrownBy(() -> service.settle(instruction.reference(), PaymentStatus.REJECTED,
                RejectionReason.ACCOUNT_NOT_FOUND)).isInstanceOf(PaymentAlreadySettledException.class);
    }

    @Test
    void validatesTheSettlement() {
        UUID reference = instruction("40029004").reference();

        assertThatThrownBy(() -> service.settle(reference, PaymentStatus.PROCESSING, null))
                .isInstanceOf(InvalidSettlementException.class);
        assertThatThrownBy(() -> service.settle(reference, PaymentStatus.REJECTED, null))
                .isInstanceOf(InvalidSettlementException.class);
        assertThatThrownBy(() -> service.settle(reference, PaymentStatus.ACCEPTED, RejectionReason.UNKNOWN_BANK))
                .isInstanceOf(InvalidSettlementException.class);
        assertThatThrownBy(() -> service.settle(reference, PaymentStatus.ACCEPTED, null))
                .isInstanceOf(PaymentNotFoundException.class);
    }

    @Test
    void processesConcurrentDeliveriesOfTheSameReferenceOnce() throws Exception {
        PaymentInstruction instruction = instruction("40021937");
        int deliveries = 50;
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Payment>> results = new CopyOnWriteArrayList<>();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < deliveries; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    return service.submit(instruction);
                }));
            }
            start.countDown();
        }

        for (Future<Payment> result : results) {
            assertThat(result.get()).isEqualTo(service.find(instruction.reference()));
        }
        assertThat(service.inspect(instruction.reference()).deliveries()).isEqualTo(deliveries);
    }

    private static PaymentInstruction instruction(String accountNumber) {
        return new PaymentInstruction(UUID.randomUUID(), "NOVBNK01", ACME, accountNumber, new BigDecimal("250.00"),
                "USD");
    }
}

package com.novicebank.transfer.domain.transfer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Currency;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class TransferTest {

    private static final Instant NOW = Instant.parse("2026-12-14T16:02:10Z");
    private static final Instant LATER = NOW.plusSeconds(1);
    private static final Currency USD = Currency.getInstance("USD");
    private static final TransferDestination INTERNAL =
            new TransferDestination.Internal(new AccountNumber("731904628559"));
    private static final TransferDestination INTERBANK =
            new TransferDestination.Interbank(new BankCode("ACMEBK01"), new ExternalAccountNumber("40021937"));
    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final NetworkRetryPolicy POLICY = new NetworkRetryPolicy(Duration.ofSeconds(10),
            Duration.ofSeconds(5), Duration.ofMinutes(2), WINDOW);

    @Test
    void startsPendingAndKeepsOnlyTheMaskedDestination() {
        Transfer transfer = internal("150.5", "Dinner");

        assertThat(transfer.status()).isEqualTo(TransferStatus.PENDING);
        assertThat(transfer.type()).isEqualTo(TransferType.INTERNAL);
        assertThat(transfer.destinationBankCode()).isNull();
        assertThat(transfer.maskedDestinationAccountNumber()).isEqualTo("********8559");
        assertThat(transfer.amount()).isEqualTo(new BigDecimal("150.50"));
        assertThat(transfer.statusChangedAt()).isEqualTo(NOW);
        assertThat(transfer.completedAt()).isNull();
        assertThat(transfer.rejectionReason()).isNull();
    }

    @Test
    void startsAnInterbankTransferPendingWithTheBankCodeAndTheMaskedExternalNumber() {
        Transfer transfer = interbank();

        assertThat(transfer.status()).isEqualTo(TransferStatus.PENDING);
        assertThat(transfer.type()).isEqualTo(TransferType.INTERBANK);
        assertThat(transfer.destinationBankCode()).isEqualTo(new BankCode("ACMEBK01"));
        assertThat(transfer.maskedDestinationAccountNumber()).isEqualTo("****1937");
    }

    @Test
    void completesAPendingInternalTransferWhenItIsPosted() {
        Transfer transfer = internal("10.00", null);

        assertThat(transfer.markPosted(LATER)).isTrue();

        assertThat(transfer.status()).isEqualTo(TransferStatus.COMPLETED);
        assertThat(transfer.completedAt()).isEqualTo(LATER);
        assertThat(transfer.statusChangedAt()).isEqualTo(LATER);
    }

    @Test
    void ignoresAnInternalPostingForAnInterbankTransfer() {
        Transfer transfer = interbank();

        assertThat(transfer.markPosted(LATER)).isFalse();

        assertThat(transfer.status()).isEqualTo(TransferStatus.PENDING);
    }

    @Test
    void rejectsAPendingTransferWithItsReason() {
        Transfer transfer = internal("10.00", null);

        assertThat(transfer.reject("INSUFFICIENT_FUNDS", LATER)).isTrue();

        assertThat(transfer.status()).isEqualTo(TransferStatus.REJECTED);
        assertThat(transfer.rejectionReason()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(transfer.completedAt()).isEqualTo(LATER);
    }

    @Test
    void rejectsAPendingInterbankTransferWhoseReservationFailed() {
        Transfer transfer = interbank();

        assertThat(transfer.reject("INSUFFICIENT_FUNDS", LATER)).isTrue();

        assertThat(transfer.status()).isEqualTo(TransferStatus.REJECTED);
        assertThat(transfer.rejectionReason()).isEqualTo("INSUFFICIENT_FUNDS");
    }

    @Test
    void ignoresAnyOutcomeOnceCompleted() {
        Transfer transfer = internal("10.00", null);
        transfer.markPosted(LATER);

        assertThat(transfer.markPosted(LATER.plusSeconds(5))).isFalse();
        assertThat(transfer.reject("INSUFFICIENT_FUNDS", LATER.plusSeconds(5))).isFalse();

        assertThat(transfer.status()).isEqualTo(TransferStatus.COMPLETED);
        assertThat(transfer.completedAt()).isEqualTo(LATER);
        assertThat(transfer.rejectionReason()).isNull();
    }

    @Test
    void ignoresAnyOutcomeOnceRejected() {
        Transfer transfer = internal("10.00", null);
        transfer.reject("SAME_ACCOUNT", LATER);

        assertThat(transfer.markPosted(LATER.plusSeconds(5))).isFalse();
        assertThat(transfer.reject("INSUFFICIENT_FUNDS", LATER.plusSeconds(5))).isFalse();

        assertThat(transfer.status()).isEqualTo(TransferStatus.REJECTED);
        assertThat(transfer.rejectionReason()).isEqualTo("SAME_ACCOUNT");
    }

    @Test
    void followsTheHappyPathOfTheSaga() {
        Transfer transfer = interbank();

        assertThat(transfer.markFundsReserved(at(1), at(1))).isTrue();
        assertThat(transfer.status()).isEqualTo(TransferStatus.FUNDS_RESERVED);
        assertThat(transfer.acceptByNetwork(at(2))).isTrue();
        assertThat(transfer.status()).isEqualTo(TransferStatus.CAPTURING);
        assertThat(transfer.completedAt()).isNull();
        assertThat(transfer.markFundsCaptured(at(3))).isTrue();

        assertThat(transfer.status()).isEqualTo(TransferStatus.COMPLETED);
        assertThat(transfer.statusChangedAt()).isEqualTo(at(3));
        assertThat(transfer.completedAt()).isEqualTo(at(3));
        assertThat(transfer.rejectionReason()).isNull();
    }

    @Test
    void compensatesWhenTheNetworkRejectsThePayment() {
        Transfer transfer = reserved();

        assertThat(transfer.rejectByNetwork("BENEFICIARY_ACCOUNT_NOT_FOUND", at(2))).isTrue();
        assertThat(transfer.status()).isEqualTo(TransferStatus.RELEASING);
        assertThat(transfer.rejectionReason()).isEqualTo("BENEFICIARY_ACCOUNT_NOT_FOUND");
        assertThat(transfer.completedAt()).isNull();
        assertThat(transfer.markFundsReleased(at(3))).isTrue();

        assertThat(transfer.status()).isEqualTo(TransferStatus.REJECTED);
        assertThat(transfer.rejectionReason()).isEqualTo("BENEFICIARY_ACCOUNT_NOT_FOUND");
        assertThat(transfer.completedAt()).isEqualTo(at(3));
    }

    @Test
    void keepsTheHoldWhileTheNetworkAnswerIsUnknownAndReconcilesItLater() {
        Transfer accepted = reserved();
        Transfer rejected = reserved();

        assertThat(accepted.markConfirmationUnknown(at(2), POLICY)).isTrue();
        assertThat(rejected.markConfirmationUnknown(at(2), POLICY)).isTrue();
        assertThat(accepted.status()).isEqualTo(TransferStatus.CONFIRMATION_UNKNOWN);

        assertThat(accepted.acceptByNetwork(at(3))).isTrue();
        assertThat(rejected.rejectByNetwork("BENEFICIARY_BANK_REJECTED", at(3))).isTrue();
        assertThat(accepted.status()).isEqualTo(TransferStatus.CAPTURING);
        assertThat(rejected.status()).isEqualTo(TransferStatus.RELEASING);
    }

    @Test
    void escalatesToManualReviewAndLetsAnOperatorDecide() {
        Transfer confirmed = unconfirmed();
        Transfer discarded = unconfirmed();

        assertThat(confirmed.escalateToManualReview(at(3))).isTrue();
        assertThat(discarded.escalateToManualReview(at(3))).isTrue();
        assertThat(confirmed.status()).isEqualTo(TransferStatus.MANUAL_REVIEW);

        assertThat(confirmed.resolveByOperator(resolution(ResolutionDecision.CONFIRM, at(4)))).isTrue();
        assertThat(discarded.resolveByOperator(resolution(ResolutionDecision.DISCARD, at(4)))).isTrue();
        assertThat(confirmed.status()).isEqualTo(TransferStatus.CAPTURING);
        assertThat(discarded.status()).isEqualTo(TransferStatus.RELEASING);
        assertThat(discarded.rejectionReason()).isEqualTo(Transfer.DISCARDED_BY_OPERATOR);
        assertThat(confirmed.resolution()).isEqualTo(resolution(ResolutionDecision.CONFIRM, at(4)));
        assertThat(discarded.resolution()).isEqualTo(resolution(ResolutionDecision.DISCARD, at(4)));
    }

    @Test
    void rf07_15_neverReleasesATransferThatTheNetworkAccepted() {
        Transfer transfer = reserved();
        transfer.acceptByNetwork(at(2));

        assertThat(transfer.rejectByNetwork("BENEFICIARY_BANK_REJECTED", at(3))).isFalse();
        assertThat(transfer.resolveByOperator(resolution(ResolutionDecision.DISCARD, at(3)))).isFalse();
        assertThat(transfer.markFundsReleased(at(3))).isFalse();
        assertThat(transfer.reject("INSUFFICIENT_FUNDS", at(3))).isFalse();

        assertThat(transfer.status()).isEqualTo(TransferStatus.CAPTURING);
        assertThat(transfer.rejectionReason()).isNull();
        assertThat(transfer.statusChangedAt()).isEqualTo(at(2));
    }

    @Test
    void neverCapturesATransferWhoseFundsAreBeingReleased() {
        Transfer transfer = reserved();
        transfer.rejectByNetwork("BENEFICIARY_ACCOUNT_NOT_FOUND", at(2));

        assertThat(transfer.acceptByNetwork(at(3))).isFalse();
        assertThat(transfer.resolveByOperator(resolution(ResolutionDecision.CONFIRM, at(3)))).isFalse();
        assertThat(transfer.markFundsCaptured(at(3))).isFalse();

        assertThat(transfer.status()).isEqualTo(TransferStatus.RELEASING);
    }

    @Test
    void rf07_7_schedulesTheDispatchWhenTheFundsAreReservedAndStopsOnceTheNetworkAnswers() {
        Transfer accepted = reserved();
        Transfer rejected = reserved();

        assertThat(accepted.network().nextAttemptAt()).isEqualTo(at(1));
        assertThat(accepted.acceptByNetwork(at(2))).isTrue();
        assertThat(rejected.rejectByNetwork("BENEFICIARY_ACCOUNT_NOT_FOUND", at(2))).isTrue();

        assertThat(accepted.network().nextAttemptAt()).isNull();
        assertThat(rejected.network().nextAttemptAt()).isNull();
    }

    @Test
    void rf07_12_postponesTheDispatchWithoutChangingTheStatus() {
        Transfer transfer = reserved();

        assertThat(transfer.postponeDispatch(at(11))).isTrue();

        assertThat(transfer.status()).isEqualTo(TransferStatus.FUNDS_RESERVED);
        assertThat(transfer.statusChangedAt()).isEqualTo(at(1));
        assertThat(transfer.network().nextAttemptAt()).isEqualTo(at(11));
    }

    @Test
    void rf08_1_schedulesTheFirstQueryAndTheDeadlineWhenTheAnswerIsUnknown() {
        Transfer transfer = unconfirmed();

        assertThat(transfer.network().nextAttemptAt()).isEqualTo(at(2).plusSeconds(5));
        assertThat(transfer.network().reconciliationDeadline()).isEqualTo(at(2).plus(WINDOW));
        assertThat(transfer.network().queries()).isZero();
        assertThat(transfer.reconciliationExpired(at(2).plus(WINDOW).minusMillis(1))).isFalse();
        assertThat(transfer.reconciliationExpired(at(2).plus(WINDOW))).isTrue();
    }

    @Test
    void rf08_8_recordsEveryQueryAndBacksOffBetweenThem() {
        Transfer transfer = unconfirmed();

        assertThat(transfer.recordNetworkQuery("PROCESSING", at(7))).isTrue();
        assertThat(transfer.scheduleNextQuery(POLICY, at(7), 0)).isTrue();
        assertThat(transfer.network().nextAttemptAt()).isEqualTo(at(12));
        transfer.recordNetworkQuery("NO_ANSWER", at(12));
        transfer.scheduleNextQuery(POLICY, at(12), 0);

        assertThat(transfer.network().queries()).isEqualTo(2);
        assertThat(transfer.network().lastQueriedAt()).isEqualTo(at(12));
        assertThat(transfer.network().lastAnswer()).isEqualTo("NO_ANSWER");
        assertThat(transfer.network().nextAttemptAt()).isEqualTo(at(22));
        assertThat(transfer.status()).isEqualTo(TransferStatus.CONFIRMATION_UNKNOWN);
        assertThat(transfer.statusChangedAt()).isEqualTo(at(2));
    }

    @Test
    void rf08_7_neverSchedulesAQueryAfterTheDeadline() {
        Transfer transfer = unconfirmed();
        Instant deadline = at(2).plus(WINDOW);
        transfer.recordNetworkQuery("PROCESSING", deadline.minusSeconds(1));

        transfer.scheduleNextQuery(POLICY, deadline.minusSeconds(1), 0);

        assertThat(transfer.network().nextAttemptAt()).isEqualTo(deadline);
    }

    @Test
    void ca08_5_keepsTheReconciliationHistoryWhenEscalatingToManualReview() {
        Transfer transfer = unconfirmed();
        transfer.recordNetworkQuery("PROCESSING", at(7));

        assertThat(transfer.escalateToManualReview(at(8))).isTrue();

        assertThat(transfer.status()).isEqualTo(TransferStatus.MANUAL_REVIEW);
        assertThat(transfer.network().nextAttemptAt()).isNull();
        assertThat(transfer.network().queries()).isEqualTo(1);
        assertThat(transfer.network().lastAnswer()).isEqualTo("PROCESSING");
        assertThat(transfer.network().reconciliationDeadline()).isEqualTo(at(2).plus(WINDOW));
        assertThat(transfer.reconciliationExpired(at(2).plus(WINDOW))).isFalse();
    }

    @Test
    void refusesANetworkProgressThatDoesNotMatchTheStatus() {
        NetworkProgress scheduled = new NetworkProgress(NOW, null, 0, null, null);
        NetworkProgress withoutDeadline = new NetworkProgress(null, null, 0, null, null);

        assertThatIllegalArgumentException().isThrownBy(() -> restored(TransferStatus.CAPTURING, scheduled));
        assertThatIllegalArgumentException().isThrownBy(() -> restored(TransferStatus.FUNDS_RESERVED,
                NetworkProgress.NONE));
        assertThatIllegalArgumentException().isThrownBy(() -> restored(TransferStatus.MANUAL_REVIEW,
                withoutDeadline));
        assertThatIllegalArgumentException().isThrownBy(() -> new NetworkProgress(null, null, 1, null, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new NetworkProgress(null, null, 0, null,
                "X".repeat(31)));
    }

    @ParameterizedTest
    @EnumSource(TransferStatus.class)
    void allowsOnlyTheTransitionsOfTheStateDiagram(TransferStatus from) {
        assertAllowedFrom(from, "markFundsReserved", t -> t.markFundsReserved(LATER, LATER), TransferStatus.PENDING);
        assertAllowedFrom(from, "acceptByNetwork", t -> t.acceptByNetwork(LATER),
                TransferStatus.FUNDS_RESERVED, TransferStatus.CONFIRMATION_UNKNOWN);
        assertAllowedFrom(from, "rejectByNetwork", t -> t.rejectByNetwork("BENEFICIARY_BANK_REJECTED", LATER),
                TransferStatus.FUNDS_RESERVED, TransferStatus.CONFIRMATION_UNKNOWN);
        assertAllowedFrom(from, "markConfirmationUnknown", t -> t.markConfirmationUnknown(LATER, POLICY),
                TransferStatus.FUNDS_RESERVED);
        assertAllowedFrom(from, "escalateToManualReview", t -> t.escalateToManualReview(LATER),
                TransferStatus.CONFIRMATION_UNKNOWN);
        assertAllowedFrom(from, "resolveByOperator(CONFIRM)",
                t -> t.resolveByOperator(resolution(ResolutionDecision.CONFIRM, LATER)), TransferStatus.MANUAL_REVIEW);
        assertAllowedFrom(from, "resolveByOperator(DISCARD)",
                t -> t.resolveByOperator(resolution(ResolutionDecision.DISCARD, LATER)), TransferStatus.MANUAL_REVIEW);
        assertAllowedFrom(from, "markFundsCaptured", t -> t.markFundsCaptured(LATER), TransferStatus.CAPTURING);
        assertAllowedFrom(from, "markFundsReleased", t -> t.markFundsReleased(LATER), TransferStatus.RELEASING);
        assertAllowedFrom(from, "reject", t -> t.reject("INSUFFICIENT_FUNDS", LATER), TransferStatus.PENDING);
        assertAllowedFrom(from, "postponeDispatch", t -> t.postponeDispatch(LATER), TransferStatus.FUNDS_RESERVED);
        assertAllowedFrom(from, "recordNetworkQuery", t -> t.recordNetworkQuery("PROCESSING", LATER),
                TransferStatus.CONFIRMATION_UNKNOWN);
        assertAllowedFrom(from, "scheduleNextQuery", t -> t.scheduleNextQuery(POLICY, LATER, 0),
                TransferStatus.CONFIRMATION_UNKNOWN);
    }

    @Test
    void refusesAnInconsistentTypeStatusAndBankCode() {
        assertThatIllegalArgumentException().isThrownBy(() -> restoredInternal(TransferStatus.FUNDS_RESERVED, null));
        assertThatIllegalArgumentException().isThrownBy(() -> restoredInternal(TransferStatus.PENDING,
                new BankCode("ACMEBK01")));
        assertThatIllegalArgumentException().isThrownBy(() -> Transfer.restore(TransferId.newId(),
                TransferType.INTERBANK, new CustomerId("alice"), UUID.randomUUID(), null, "****1937",
                new BigDecimal("10.00"), USD, null, NOW, TransferStatus.PENDING, NOW, null, null, NetworkProgress.NONE, null));
    }

    @Test
    void keepsNoDecisionWhenTheOperatorCannotResolve() {
        Transfer transfer = unconfirmed();

        assertThat(transfer.resolveByOperator(resolution(ResolutionDecision.CONFIRM, at(3)))).isFalse();

        assertThat(transfer.resolution()).isNull();
        assertThat(transfer.status()).isEqualTo(TransferStatus.CONFIRMATION_UNKNOWN);
    }

    @Test
    void refusesAnOperatorDecisionThatDoesNotMatchTheStatus() {
        assertThatIllegalArgumentException().isThrownBy(() -> restoredWithResolution(TransferStatus.RELEASING,
                ResolutionDecision.CONFIRM));
        assertThatIllegalArgumentException().isThrownBy(() -> restoredWithResolution(TransferStatus.COMPLETED,
                ResolutionDecision.DISCARD));
        assertThatIllegalArgumentException().isThrownBy(() -> restoredWithResolution(TransferStatus.MANUAL_REVIEW,
                ResolutionDecision.CONFIRM));
        assertThat(restoredWithResolution(TransferStatus.COMPLETED, ResolutionDecision.CONFIRM).resolution())
                .isNotNull();
        assertThat(restoredWithResolution(TransferStatus.REJECTED, ResolutionDecision.DISCARD).resolution())
                .isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "          ", "Too short", "x"})
    void refusesResolutionNotesShorterThanTenCharactersOrBlank(String note) {
        assertThatIllegalArgumentException().isThrownBy(() -> new OperatorResolution(new OperatorId("oscar"),
                ResolutionDecision.DISCARD, note, NOW));
    }

    @Test
    void acceptsResolutionNotesOfBetweenTenAndFiveHundredCharacters() {
        assertThat(new OperatorResolution(new OperatorId("oscar"), ResolutionDecision.DISCARD, "x".repeat(10), NOW)
                .note()).hasSize(10);
        assertThat(new OperatorResolution(new OperatorId("oscar"), ResolutionDecision.DISCARD, "x".repeat(500), NOW)
                .note()).hasSize(500);
        assertThatIllegalArgumentException().isThrownBy(() -> new OperatorResolution(new OperatorId("oscar"),
                ResolutionDecision.DISCARD, "x".repeat(501), NOW));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1.00", "0.001", "10.005"})
    void refusesInvalidAmounts(String amount) {
        assertThatIllegalArgumentException().isThrownBy(() -> internal(amount, null));
    }

    @Test
    void refusesDescriptionsLongerThan140Characters() {
        assertThatIllegalArgumentException().isThrownBy(() -> internal("1.00", "x".repeat(141)));
        assertThat(internal("1.00", "x".repeat(140)).description()).hasSize(140);
    }

    @Test
    void treatsABlankDescriptionAsMissing() {
        assertThat(internal("1.00", "   ").description()).isNull();
    }

    @Test
    void refusesBlankOrTooLongRejectionReasons() {
        Transfer transfer = internal("1.00", null);
        Transfer awaitingNetwork = reserved();

        assertThatIllegalArgumentException().isThrownBy(() -> transfer.reject(" ", LATER));
        assertThatIllegalArgumentException().isThrownBy(() -> awaitingNetwork.rejectByNetwork("X".repeat(61), LATER));
        assertThat(transfer.status()).isEqualTo(TransferStatus.PENDING);
        assertThat(awaitingNetwork.status()).isEqualTo(TransferStatus.FUNDS_RESERVED);
    }

    private static void assertAllowedFrom(TransferStatus from, String transition, Predicate<Transfer> apply,
                                          TransferStatus... allowed) {
        Set<TransferStatus> allowedFrom = Set.of(allowed);
        Transfer transfer = restoredInterbank(from, from == TransferStatus.RELEASING || from == TransferStatus.REJECTED
                ? "BENEFICIARY_BANK_REJECTED" : null, from.isFinal() ? NOW : null);

        assertThat(apply.test(transfer)).as("%s from %s", transition, from).isEqualTo(allowedFrom.contains(from));
        if (!allowedFrom.contains(from)) {
            assertThat(transfer.status()).as("status after a refused %s", transition).isEqualTo(from);
            assertThat(transfer.statusChangedAt()).isEqualTo(NOW);
        }
    }

    private static OperatorResolution resolution(ResolutionDecision decision, Instant at) {
        return new OperatorResolution(new OperatorId("oscar"), decision, "Checked with ACME by phone.", at);
    }

    private static Instant at(int seconds) {
        return NOW.plusSeconds(seconds);
    }

    private static Transfer internal(String amount, String description) {
        return Transfer.request(TransferId.newId(), new CustomerId("alice"), UUID.randomUUID(), INTERNAL,
                new BigDecimal(amount), USD, description, NOW);
    }

    private static Transfer interbank() {
        return Transfer.request(TransferId.newId(), new CustomerId("alice"), UUID.randomUUID(), INTERBANK,
                new BigDecimal("250.00"), USD, "Rent", NOW);
    }

    private static Transfer reserved() {
        Transfer transfer = interbank();
        transfer.markFundsReserved(at(1), at(1));
        return transfer;
    }

    private static Transfer unconfirmed() {
        Transfer transfer = reserved();
        transfer.markConfirmationUnknown(at(2), POLICY);
        return transfer;
    }

    private static Transfer restoredInternal(TransferStatus status, BankCode bankCode) {
        return Transfer.restore(TransferId.newId(), TransferType.INTERNAL, new CustomerId("alice"), UUID.randomUUID(),
                bankCode, "********8559", new BigDecimal("10.00"), USD, null, NOW, status, NOW, null, null,
                progressFor(status), null);
    }

    private static Transfer restoredInterbank(TransferStatus status, String rejectionReason, Instant completedAt) {
        return Transfer.restore(TransferId.newId(), TransferType.INTERBANK, new CustomerId("alice"),
                UUID.randomUUID(), new BankCode("ACMEBK01"), "****1937", new BigDecimal("10.00"), USD, null, NOW,
                status, NOW, rejectionReason, completedAt, progressFor(status), null);
    }

    private static Transfer restoredWithResolution(TransferStatus status, ResolutionDecision decision) {
        String rejectionReason = status == TransferStatus.RELEASING || status == TransferStatus.REJECTED
                ? Transfer.DISCARDED_BY_OPERATOR : null;
        return Transfer.restore(TransferId.newId(), TransferType.INTERBANK, new CustomerId("alice"),
                UUID.randomUUID(), new BankCode("ACMEBK01"), "****1937", new BigDecimal("10.00"), USD, null, NOW,
                status, NOW, rejectionReason, status.isFinal() ? NOW : null, progressFor(status),
                resolution(decision, NOW));
    }

    private static Transfer restored(TransferStatus status, NetworkProgress network) {
        return Transfer.restore(TransferId.newId(), TransferType.INTERBANK, new CustomerId("alice"),
                UUID.randomUUID(), new BankCode("ACMEBK01"), "****1937", new BigDecimal("10.00"), USD, null, NOW,
                status, NOW, null, null, network, null);
    }

    private static NetworkProgress progressFor(TransferStatus status) {
        boolean awaitingNetwork = status == TransferStatus.FUNDS_RESERVED
                || status == TransferStatus.CONFIRMATION_UNKNOWN;
        boolean reconciled = status == TransferStatus.CONFIRMATION_UNKNOWN
                || status == TransferStatus.MANUAL_REVIEW;
        return new NetworkProgress(awaitingNetwork ? NOW : null, reconciled ? NOW.plus(WINDOW) : null, 0, null, null);
    }
}

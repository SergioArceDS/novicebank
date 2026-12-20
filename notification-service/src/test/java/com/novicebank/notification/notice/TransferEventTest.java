package com.novicebank.notification.notice;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class TransferEventTest {

    private static final Instant NOW = Instant.parse("2026-12-20T10:15:00Z");

    @Test
    void internalCompletedNotifiesInitiatorAndDestinationOwner() {
        TransferEvent event = new TransferEvent.Completed(UUID.randomUUID(), internal(), "alice", "bob");

        assertThat(event.notices()).containsExactly(
                new NoticeDraft(NoticeType.TRANSFER_SENT, "alice"),
                new NoticeDraft(NoticeType.TRANSFER_RECEIVED, "bob"));
    }

    @Test
    void transferBetweenOwnAccountsNotifiesBothFactsToTheSameCustomer() {
        TransferEvent event = new TransferEvent.Completed(UUID.randomUUID(), internal(), "alice", "alice");

        assertThat(event.notices()).containsExactly(
                new NoticeDraft(NoticeType.TRANSFER_SENT, "alice"),
                new NoticeDraft(NoticeType.TRANSFER_RECEIVED, "alice"));
    }

    @Test
    void interbankCompletedOnlyNotifiesInitiator() {
        TransferEvent event = new TransferEvent.Completed(UUID.randomUUID(), interbank(), "alice", null);

        assertThat(event.notices()).containsExactly(new NoticeDraft(NoticeType.TRANSFER_SENT, "alice"));
    }

    @Test
    void rejectedAndUnderReviewNotifyInitiator() {
        TransferEvent rejected = new TransferEvent.Rejected(UUID.randomUUID(), interbank(), "alice",
                "BENEFICIARY_ACCOUNT_NOT_FOUND");
        TransferEvent underReview = new TransferEvent.UnderReview(UUID.randomUUID(), interbank(), "alice");

        assertThat(rejected.notices()).containsExactly(new NoticeDraft(NoticeType.TRANSFER_REJECTED, "alice"));
        assertThat(rejected.rejectionReason()).isEqualTo("BENEFICIARY_ACCOUNT_NOT_FOUND");
        assertThat(underReview.notices())
                .containsExactly(new NoticeDraft(NoticeType.TRANSFER_UNDER_REVIEW, "alice"));
        assertThat(underReview.rejectionReason()).isNull();
    }

    @Test
    void destinationOwnerOnlyComesWithInternalTransfers() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TransferEvent.Completed(UUID.randomUUID(), internal(), "alice", null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TransferEvent.Completed(UUID.randomUUID(), interbank(), "alice", "bob"));
    }

    @Test
    void onlyInterbankTransfersGoToManualReview() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TransferEvent.UnderReview(UUID.randomUUID(), internal(), "alice"));
    }

    @Test
    void customerIdsAndReasonsAreValidated() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TransferEvent.Completed(UUID.randomUUID(), interbank(), " ", null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TransferEvent.Completed(UUID.randomUUID(), interbank(), "a".repeat(256), null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TransferEvent.Rejected(UUID.randomUUID(), internal(), "alice", "not a code"));
    }

    @Test
    void factRejectsFullAccountNumbersAndInconsistentBankCodes() {
        assertThatIllegalArgumentException().isThrownBy(() -> new TransferFact(UUID.randomUUID(),
                TransferType.INTERNAL, new BigDecimal("1.00"), "USD", "393962616594", null, NOW));
        assertThatIllegalArgumentException().isThrownBy(() -> new TransferFact(UUID.randomUUID(),
                TransferType.INTERNAL, new BigDecimal("1.00"), "USD", "********6594", "ACMEBK01", NOW));
        assertThatIllegalArgumentException().isThrownBy(() -> new TransferFact(UUID.randomUUID(),
                TransferType.INTERBANK, new BigDecimal("1.00"), "USD", "********1937", null, NOW));
    }

    @Test
    void factRejectsInvalidAmountsAndCurrencies() {
        assertThatIllegalArgumentException().isThrownBy(() -> new TransferFact(UUID.randomUUID(),
                TransferType.INTERNAL, new BigDecimal("0.00"), "USD", "********6594", null, NOW));
        assertThatIllegalArgumentException().isThrownBy(() -> new TransferFact(UUID.randomUUID(),
                TransferType.INTERNAL, new BigDecimal("1.001"), "USD", "********6594", null, NOW));
        assertThatIllegalArgumentException().isThrownBy(() -> new TransferFact(UUID.randomUUID(),
                TransferType.INTERNAL, new BigDecimal("1.00"), "usd", "********6594", null, NOW));
    }

    private static TransferFact internal() {
        return new TransferFact(UUID.randomUUID(), TransferType.INTERNAL, new BigDecimal("150.00"), "USD",
                "********6594", null, NOW);
    }

    private static TransferFact interbank() {
        return new TransferFact(UUID.randomUUID(), TransferType.INTERBANK, new BigDecimal("250.00"), "USD",
                "********1937", "ACMEBK01", NOW);
    }
}

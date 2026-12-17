package com.novicebank.transfer.domain.transfer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class TransferTest {

    private static final Instant NOW = Instant.parse("2026-12-14T16:02:10Z");
    private static final Instant LATER = NOW.plusSeconds(1);
    private static final Currency USD = Currency.getInstance("USD");
    private static final AccountNumber DESTINATION = new AccountNumber("731904628559");

    @Test
    void startsPendingAndKeepsOnlyTheMaskedDestination() {
        Transfer transfer = pending("150.5", "Dinner");

        assertThat(transfer.status()).isEqualTo(TransferStatus.PENDING);
        assertThat(transfer.type()).isEqualTo(TransferType.INTERNAL);
        assertThat(transfer.maskedDestinationAccountNumber()).isEqualTo("********8559");
        assertThat(transfer.amount()).isEqualTo(new BigDecimal("150.50"));
        assertThat(transfer.completedAt()).isNull();
        assertThat(transfer.rejectionReason()).isNull();
    }

    @Test
    void completesAPendingTransfer() {
        Transfer transfer = pending("10.00", null);

        assertThat(transfer.complete(LATER)).isTrue();

        assertThat(transfer.status()).isEqualTo(TransferStatus.COMPLETED);
        assertThat(transfer.completedAt()).isEqualTo(LATER);
    }

    @Test
    void rejectsAPendingTransferWithItsReason() {
        Transfer transfer = pending("10.00", null);

        assertThat(transfer.reject("INSUFFICIENT_FUNDS", LATER)).isTrue();

        assertThat(transfer.status()).isEqualTo(TransferStatus.REJECTED);
        assertThat(transfer.rejectionReason()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(transfer.completedAt()).isEqualTo(LATER);
    }

    @Test
    void ignoresAnyOutcomeOnceCompleted() {
        Transfer transfer = pending("10.00", null);
        transfer.complete(LATER);

        assertThat(transfer.complete(LATER.plusSeconds(5))).isFalse();
        assertThat(transfer.reject("INSUFFICIENT_FUNDS", LATER.plusSeconds(5))).isFalse();

        assertThat(transfer.status()).isEqualTo(TransferStatus.COMPLETED);
        assertThat(transfer.completedAt()).isEqualTo(LATER);
        assertThat(transfer.rejectionReason()).isNull();
    }

    @Test
    void ignoresAnyOutcomeOnceRejected() {
        Transfer transfer = pending("10.00", null);
        transfer.reject("SAME_ACCOUNT", LATER);

        assertThat(transfer.complete(LATER.plusSeconds(5))).isFalse();
        assertThat(transfer.reject("INSUFFICIENT_FUNDS", LATER.plusSeconds(5))).isFalse();

        assertThat(transfer.status()).isEqualTo(TransferStatus.REJECTED);
        assertThat(transfer.rejectionReason()).isEqualTo("SAME_ACCOUNT");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1.00", "0.001", "10.005"})
    void refusesInvalidAmounts(String amount) {
        assertThatIllegalArgumentException().isThrownBy(() -> pending(amount, null));
    }

    @Test
    void refusesDescriptionsLongerThan140Characters() {
        assertThatIllegalArgumentException().isThrownBy(() -> pending("1.00", "x".repeat(141)));
        assertThat(pending("1.00", "x".repeat(140)).description()).hasSize(140);
    }

    @Test
    void treatsABlankDescriptionAsMissing() {
        assertThat(pending("1.00", "   ").description()).isNull();
    }

    @Test
    void refusesBlankRejectionReasons() {
        Transfer transfer = pending("1.00", null);

        assertThatIllegalArgumentException().isThrownBy(() -> transfer.reject(" ", LATER));
        assertThat(transfer.status()).isEqualTo(TransferStatus.PENDING);
    }

    private static Transfer pending(String amount, String description) {
        return Transfer.requestInternal(TransferId.newId(), new CustomerId("alice"), UUID.randomUUID(), DESTINATION,
                new BigDecimal(amount), USD, description, NOW);
    }
}

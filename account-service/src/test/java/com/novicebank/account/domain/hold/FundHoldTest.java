package com.novicebank.account.domain.hold;

import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.ledger.LedgerTransactionId;
import com.novicebank.account.domain.money.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class FundHoldTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final Instant RESERVED_AT = Instant.parse("2026-12-20T10:15:00Z");
    private static final Instant LATER = RESERVED_AT.plusSeconds(1);

    @Test
    void startsActiveAndUnresolved() {
        FundHold hold = newHold();

        assertThat(hold.status()).isEqualTo(FundHoldStatus.ACTIVE);
        assertThat(hold.resolvedAt()).isNull();
        assertThat(hold.ledgerTransactionId()).isNull();
    }

    @Test
    void captureRecordsTheLedgerTransaction() {
        FundHold hold = newHold();
        LedgerTransactionId transaction = LedgerTransactionId.newId();

        hold.capture(transaction, LATER);

        assertThat(hold.status()).isEqualTo(FundHoldStatus.CAPTURED);
        assertThat(hold.resolvedAt()).isEqualTo(LATER);
        assertThat(hold.ledgerTransactionId()).isEqualTo(transaction);
    }

    @Test
    void releaseResolvesWithoutALedgerTransaction() {
        FundHold hold = newHold();

        hold.release(LATER);

        assertThat(hold.status()).isEqualTo(FundHoldStatus.RELEASED);
        assertThat(hold.resolvedAt()).isEqualTo(LATER);
        assertThat(hold.ledgerTransactionId()).isNull();
    }

    @Test
    void aResolvedHoldCannotChangeAgain() {
        FundHold captured = newHold();
        captured.capture(LedgerTransactionId.newId(), LATER);
        FundHold released = newHold();
        released.release(LATER);

        assertThatIllegalStateException().isThrownBy(() -> captured.release(LATER));
        assertThatIllegalStateException().isThrownBy(() -> captured.capture(LedgerTransactionId.newId(), LATER));
        assertThatIllegalStateException().isThrownBy(() -> released.capture(LedgerTransactionId.newId(), LATER));
        assertThatIllegalStateException().isThrownBy(() -> released.release(LATER));
    }

    @Test
    void rejectsInconsistentRestoredStates() {
        Money amount = usd("10.00");

        assertThatIllegalArgumentException().isThrownBy(() -> FundHold.restore(FundHoldId.newId(), UUID.randomUUID(),
                AccountId.newId(), amount, RESERVED_AT, FundHoldStatus.CAPTURED, LATER, null));
        assertThatIllegalArgumentException().isThrownBy(() -> FundHold.restore(FundHoldId.newId(), UUID.randomUUID(),
                AccountId.newId(), amount, RESERVED_AT, FundHoldStatus.RELEASED, null, null));
        assertThatIllegalArgumentException().isThrownBy(() -> FundHold.restore(FundHoldId.newId(), UUID.randomUUID(),
                AccountId.newId(), amount, RESERVED_AT, FundHoldStatus.ACTIVE, null, LedgerTransactionId.newId()));
    }

    @Test
    void rejectsANonPositiveAmount() {
        assertThatIllegalArgumentException().isThrownBy(() -> FundHold.place(UUID.randomUUID(), AccountId.newId(),
                Money.zero(USD), RESERVED_AT));
    }

    private static FundHold newHold() {
        return FundHold.place(UUID.randomUUID(), AccountId.newId(), usd("250.00"), RESERVED_AT);
    }

    private static Money usd(String amount) {
        return new Money(new BigDecimal(amount), USD);
    }
}

package com.novicebank.account.domain.ledger;

import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.money.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class LedgerTransactionTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final Instant NOW = Instant.parse("2026-12-14T15:30:00Z");

    @Test
    void acceptsBalancedEntries() {
        LedgerTransaction transaction = LedgerTransaction.post(TransactionType.DEMO_DEPOSIT, "Demo deposit", NOW, List.of(
                entry(Direction.DEBIT, "100.00"),
                entry(Direction.CREDIT, "60.00"),
                entry(Direction.CREDIT, "40.00")));

        assertThat(transaction.entries()).hasSize(3);
    }

    @Test
    void rejectsUnbalancedEntries() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> LedgerTransaction.post(TransactionType.DEMO_DEPOSIT, "Demo deposit", NOW, List.of(
                        entry(Direction.DEBIT, "100.00"),
                        entry(Direction.CREDIT, "99.99"))))
                .withMessageContaining("balance to zero");
    }

    @Test
    void rejectsASingleEntry() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> LedgerTransaction.post(TransactionType.DEMO_DEPOSIT, "Demo deposit", NOW,
                        List.of(entry(Direction.CREDIT, "1.00"))));
    }

    @Test
    void rejectsEntriesInDifferentCurrencies() {
        LedgerEntry euros = LedgerEntry.forSystemAccount(AccountId.newId(), EntryType.DEMO_DEPOSIT, Direction.CREDIT,
                new Money(BigDecimal.TEN, Currency.getInstance("EUR")));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> LedgerTransaction.post(TransactionType.DEMO_DEPOSIT, "Demo deposit", NOW,
                        List.of(entry(Direction.DEBIT, "10.00"), euros)));
    }

    @Test
    void rejectsDescriptionsLongerThan140Characters() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> LedgerTransaction.post(TransactionType.DEMO_DEPOSIT, "x".repeat(141), NOW, List.of(
                        entry(Direction.DEBIT, "1.00"),
                        entry(Direction.CREDIT, "1.00"))));
    }

    private static LedgerEntry entry(Direction direction, String amount) {
        return LedgerEntry.forSystemAccount(AccountId.newId(), EntryType.DEMO_DEPOSIT, direction,
                new Money(new BigDecimal(amount), USD));
    }
}

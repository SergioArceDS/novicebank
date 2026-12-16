package com.novicebank.account.domain.ledger;

import com.novicebank.account.domain.account.Account;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.AccountNumber;
import com.novicebank.account.domain.account.CurrencyMismatchException;
import com.novicebank.account.domain.account.OwnerId;
import com.novicebank.account.domain.money.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class DemoDepositPolicyTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final Instant NOW = Instant.parse("2026-12-14T15:30:00Z");

    private final DemoDepositPolicy policy = new DemoDepositPolicy(new BigDecimal("1000.00"), 3);
    private final AccountId funding = AccountId.newId();

    @Test
    void debitsFundingAndCreditsTheCustomer() {
        Account account = newAccount();

        LedgerTransaction transaction = policy.deposit(account, funding, usd("500.00"), 0, NOW);

        assertThat(transaction.type()).isEqualTo(TransactionType.DEMO_DEPOSIT);
        assertThat(transaction.entries())
                .extracting(LedgerEntry::accountId, LedgerEntry::direction, LedgerEntry::sequence)
                .containsExactly(
                        tuple(funding, Direction.DEBIT, null),
                        tuple(account.id(), Direction.CREDIT, 1L));
        assertThat(transaction.entries().get(1).balanceAfter()).isEqualTo(usd("500.00"));
        assertThat(account.balance()).isEqualTo(usd("500.00"));
    }

    @Test
    void enforcesTheDailyLimit() {
        Account account = newAccount();

        assertThatThrownBy(() -> policy.deposit(account, funding, usd("10.00"), 3, NOW))
                .isInstanceOf(DemoDepositLimitReachedException.class)
                .extracting("code").isEqualTo("DEMO_DEPOSIT_LIMIT_REACHED");
        assertThat(account.balance()).isEqualTo(Money.zero(USD));
    }

    @Test
    void rejectsAnotherCurrency() {
        Account account = newAccount();
        Money euros = new Money(BigDecimal.TEN, Currency.getInstance("EUR"));

        assertThatThrownBy(() -> policy.deposit(account, funding, euros, 0, NOW))
                .isInstanceOf(CurrencyMismatchException.class);
    }

    @Test
    void knowsTheMaximumAmount() {
        assertThat(policy.exceedsMaxAmount(new BigDecimal("1000.00"))).isFalse();
        assertThat(policy.exceedsMaxAmount(new BigDecimal("1000.01"))).isTrue();
    }

    private static Account newAccount() {
        return Account.open(AccountId.newId(), new AccountNumber("482019375518"), new OwnerId("alice"), USD, NOW);
    }

    private static Money usd(String amount) {
        return new Money(new BigDecimal(amount), USD);
    }
}

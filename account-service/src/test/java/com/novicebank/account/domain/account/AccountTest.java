package com.novicebank.account.domain.account;

import com.novicebank.account.domain.money.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final Instant NOW = Instant.parse("2026-12-14T15:30:00Z");

    @Test
    void opensActiveWithZeroBalances() {
        Account account = newAccount();

        assertThat(account.status()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(account.balance()).isEqualTo(Money.zero(USD));
        assertThat(account.availableBalance()).isEqualTo(Money.zero(USD));
        assertThat(account.lastSequence()).isZero();
    }

    @Test
    void creditsIncreaseTheBalanceAndTheSequence() {
        Account account = newAccount();

        AccountPosting first = account.credit(usd("100.00"));
        AccountPosting second = account.credit(usd("50.50"));

        assertThat(first).isEqualTo(new AccountPosting(1, usd("100.00")));
        assertThat(second).isEqualTo(new AccountPosting(2, usd("150.50")));
        assertThat(account.balance()).isEqualTo(usd("150.50"));
    }

    @Test
    void rejectsNonPositiveCredits() {
        Account account = newAccount();

        assertThatIllegalArgumentException().isThrownBy(() -> account.credit(Money.zero(USD)));
    }

    @Test
    void rejectsPostingsInAnotherCurrency() {
        Account account = newAccount();

        assertThatThrownBy(() -> account.ensureCanReceive("EUR"))
                .isInstanceOf(CurrencyMismatchException.class)
                .extracting("code").isEqualTo("CURRENCY_MISMATCH");
    }

    @Test
    void rejectsPostingsWhenTheAccountIsNotActive() {
        Account frozen = Account.restore(AccountId.newId(), new AccountNumber("482019375518"), new OwnerId("alice"),
                USD, NOW, AccountStatus.FROZEN, Money.zero(USD), Money.zero(USD), 0);

        assertThatThrownBy(() -> frozen.credit(usd("10.00")))
                .isInstanceOf(AccountNotActiveException.class)
                .extracting("code").isEqualTo("ACCOUNT_NOT_ACTIVE");
    }

    @Test
    void availableBalanceExcludesHeldFunds() {
        Account account = Account.restore(AccountId.newId(), new AccountNumber("482019375518"), new OwnerId("alice"),
                USD, NOW, AccountStatus.ACTIVE, usd("100.00"), usd("30.00"), 3);

        assertThat(account.availableBalance()).isEqualTo(usd("70.00"));
    }

    @Test
    void debitsDecreaseTheBalanceAndIncreaseTheSequence() {
        Account account = newAccount();
        account.credit(usd("100.00"));

        AccountPosting posting = account.debit(usd("40.00"));

        assertThat(posting).isEqualTo(new AccountPosting(2, usd("60.00")));
        assertThat(account.balance()).isEqualTo(usd("60.00"));
    }

    @Test
    void neverDebitsBeyondTheAvailableBalance() {
        Account account = Account.restore(AccountId.newId(), new AccountNumber("482019375518"), new OwnerId("alice"),
                USD, NOW, AccountStatus.ACTIVE, usd("100.00"), usd("30.00"), 3);

        assertThatThrownBy(() -> account.debit(usd("70.01"))).isInstanceOf(IllegalStateException.class);
        assertThat(account.balance()).isEqualTo(usd("100.00"));
        assertThat(account.lastSequence()).isEqualTo(3);
    }

    @Test
    void rejectsDebitsWhenTheAccountIsNotActive() {
        Account frozen = Account.restore(AccountId.newId(), new AccountNumber("482019375518"), new OwnerId("alice"),
                USD, NOW, AccountStatus.FROZEN, usd("100.00"), Money.zero(USD), 1);

        assertThatThrownBy(() -> frozen.debit(usd("10.00"))).isInstanceOf(AccountNotActiveException.class);
    }

    @Test
    void holdsReduceTheAvailableBalanceWithoutTouchingTheBalance() {
        Account account = restored(AccountStatus.ACTIVE, "100.00", "0.00", 3);

        account.placeHold(usd("60.00"));

        assertThat(account.balance()).isEqualTo(usd("100.00"));
        assertThat(account.heldBalance()).isEqualTo(usd("60.00"));
        assertThat(account.availableBalance()).isEqualTo(usd("40.00"));
        assertThat(account.lastSequence()).isEqualTo(3);
    }

    @Test
    void neverHoldsMoreThanTheAvailableBalance() {
        Account account = restored(AccountStatus.ACTIVE, "100.00", "30.00", 3);

        assertThatThrownBy(() -> account.placeHold(usd("70.01"))).isInstanceOf(IllegalStateException.class);
        assertThat(account.heldBalance()).isEqualTo(usd("30.00"));
    }

    @Test
    void rejectsHoldsWhenTheAccountIsNotActive() {
        Account frozen = restored(AccountStatus.FROZEN, "100.00", "0.00", 1);

        assertThatThrownBy(() -> frozen.placeHold(usd("10.00"))).isInstanceOf(AccountNotActiveException.class);
    }

    @Test
    void capturingAHoldDebitsTheBalanceAndIncreasesTheSequence() {
        Account account = restored(AccountStatus.ACTIVE, "100.00", "60.00", 3);

        AccountPosting posting = account.captureHold(usd("60.00"));

        assertThat(posting).isEqualTo(new AccountPosting(4, usd("40.00")));
        assertThat(account.heldBalance()).isEqualTo(Money.zero(USD));
        assertThat(account.availableBalance()).isEqualTo(usd("40.00"));
    }

    @Test
    void capturesAHoldEvenAfterTheAccountWasFrozen() {
        Account frozen = restored(AccountStatus.FROZEN, "100.00", "60.00", 3);

        frozen.captureHold(usd("60.00"));

        assertThat(frozen.balance()).isEqualTo(usd("40.00"));
    }

    @Test
    void releasingAHoldRestoresTheAvailableBalanceWithoutAPosting() {
        Account frozen = restored(AccountStatus.FROZEN, "100.00", "60.00", 3);

        frozen.releaseHold(usd("60.00"));

        assertThat(frozen.balance()).isEqualTo(usd("100.00"));
        assertThat(frozen.availableBalance()).isEqualTo(usd("100.00"));
        assertThat(frozen.lastSequence()).isEqualTo(3);
    }

    @Test
    void neverSettlesMoreThanTheHeldBalance() {
        Account account = restored(AccountStatus.ACTIVE, "100.00", "20.00", 3);

        assertThatThrownBy(() -> account.captureHold(usd("20.01"))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> account.releaseHold(usd("20.01"))).isInstanceOf(IllegalStateException.class);
        assertThat(account.balance()).isEqualTo(usd("100.00"));
        assertThat(account.heldBalance()).isEqualTo(usd("20.00"));
    }

    private static Account restored(AccountStatus status, String balance, String held, long lastSequence) {
        return Account.restore(AccountId.newId(), new AccountNumber("482019375518"), new OwnerId("alice"), USD, NOW,
                status, usd(balance), usd(held), lastSequence);
    }

    private static Account newAccount() {
        return Account.open(AccountId.newId(), new AccountNumber("482019375518"), new OwnerId("alice"), USD, NOW);
    }

    private static Money usd(String amount) {
        return new Money(new BigDecimal(amount), USD);
    }
}

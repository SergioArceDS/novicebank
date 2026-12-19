package com.novicebank.account.domain.account;

import com.novicebank.account.domain.money.Money;

import java.time.Instant;
import java.util.Currency;
import java.util.Objects;

public final class Account {

    private final AccountId id;
    private final AccountNumber number;
    private final OwnerId owner;
    private final Currency currency;
    private final Instant openedAt;
    private AccountStatus status;
    private Money balance;
    private Money heldBalance;
    private long lastSequence;

    private Account(AccountId id, AccountNumber number, OwnerId owner, Currency currency, Instant openedAt,
                    AccountStatus status, Money balance, Money heldBalance, long lastSequence) {
        this.id = Objects.requireNonNull(id, "id");
        this.number = Objects.requireNonNull(number, "number");
        this.owner = Objects.requireNonNull(owner, "owner");
        this.currency = Objects.requireNonNull(currency, "currency");
        this.openedAt = Objects.requireNonNull(openedAt, "openedAt");
        this.status = Objects.requireNonNull(status, "status");
        this.balance = requireCurrency(balance);
        this.heldBalance = requireCurrency(heldBalance);
        if (lastSequence < 0) {
            throw new IllegalArgumentException("Last sequence cannot be negative");
        }
        this.lastSequence = lastSequence;
    }

    public static Account open(AccountId id, AccountNumber number, OwnerId owner, Currency currency, Instant openedAt) {
        return new Account(id, number, owner, currency, openedAt, AccountStatus.ACTIVE,
                Money.zero(currency), Money.zero(currency), 0);
    }

    public static Account restore(AccountId id, AccountNumber number, OwnerId owner, Currency currency, Instant openedAt,
                                  AccountStatus status, Money balance, Money heldBalance, long lastSequence) {
        return new Account(id, number, owner, currency, openedAt, status, balance, heldBalance, lastSequence);
    }

    public void ensureCanReceive(String requestedCurrency) {
        if (status != AccountStatus.ACTIVE) {
            throw new AccountNotActiveException(status);
        }
        if (!currency.getCurrencyCode().equals(requestedCurrency)) {
            throw new CurrencyMismatchException(currency, requestedCurrency);
        }
    }

    public AccountPosting credit(Money amount) {
        if (!amount.isPositive()) {
            throw new IllegalArgumentException("A credit must be positive");
        }
        ensureCanReceive(amount.currency().getCurrencyCode());
        balance = balance.plus(amount);
        lastSequence++;
        return new AccountPosting(lastSequence, balance);
    }

    public AccountPosting debit(Money amount) {
        if (!amount.isPositive()) {
            throw new IllegalArgumentException("A debit must be positive");
        }
        if (status != AccountStatus.ACTIVE) {
            throw new AccountNotActiveException(status);
        }
        if (amount.isGreaterThan(availableBalance())) {
            throw new IllegalStateException("A debit cannot exceed the available balance");
        }
        balance = balance.minus(amount);
        lastSequence++;
        return new AccountPosting(lastSequence, balance);
    }

    public void placeHold(Money amount) {
        if (!amount.isPositive()) {
            throw new IllegalArgumentException("A hold must be positive");
        }
        if (status != AccountStatus.ACTIVE) {
            throw new AccountNotActiveException(status);
        }
        if (amount.isGreaterThan(availableBalance())) {
            throw new IllegalStateException("A hold cannot exceed the available balance");
        }
        heldBalance = heldBalance.plus(amount);
    }

    public AccountPosting captureHold(Money amount) {
        reduceHeldBalance(amount);
        balance = balance.minus(amount);
        lastSequence++;
        return new AccountPosting(lastSequence, balance);
    }

    public void releaseHold(Money amount) {
        reduceHeldBalance(amount);
    }

    public Money availableBalance() {
        return balance.minus(heldBalance);
    }

    public AccountId id() {
        return id;
    }

    public AccountNumber number() {
        return number;
    }

    public OwnerId owner() {
        return owner;
    }

    public Currency currency() {
        return currency;
    }

    public Instant openedAt() {
        return openedAt;
    }

    public AccountStatus status() {
        return status;
    }

    public Money balance() {
        return balance;
    }

    public Money heldBalance() {
        return heldBalance;
    }

    public long lastSequence() {
        return lastSequence;
    }

    private void reduceHeldBalance(Money amount) {
        if (!amount.isPositive()) {
            throw new IllegalArgumentException("A held amount must be positive");
        }
        if (amount.isGreaterThan(heldBalance)) {
            throw new IllegalStateException("Cannot settle more than the held balance");
        }
        heldBalance = heldBalance.minus(amount);
    }

    private Money requireCurrency(Money money) {
        Objects.requireNonNull(money, "money");
        if (!money.currency().equals(currency)) {
            throw new IllegalArgumentException("Balance currency must match the account currency");
        }
        return money;
    }
}

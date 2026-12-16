package com.novicebank.account.infrastructure.out.persistence;

import com.novicebank.account.domain.account.Account;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.AccountNumber;
import com.novicebank.account.domain.account.AccountStatus;
import com.novicebank.account.domain.account.OwnerId;
import com.novicebank.account.domain.money.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;

@Entity
@Table(name = "account")
class AccountEntity {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 10)
    private AccountKind kind;

    @Column(name = "number", length = 12)
    private String number;

    @Column(name = "system_code", length = 30)
    private String systemCode;

    @Column(name = "owner_id")
    private String ownerId;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private AccountStatus status;

    @Column(name = "balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal balance;

    @Column(name = "held_balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal heldBalance;

    @Column(name = "last_sequence", nullable = false)
    private long lastSequence;

    @Column(name = "opened_at", nullable = false)
    private Instant openedAt;

    protected AccountEntity() {
    }

    static AccountEntity fromCustomerAccount(Account account) {
        AccountEntity entity = new AccountEntity();
        entity.id = account.id().value();
        entity.kind = AccountKind.CUSTOMER;
        entity.number = account.number().value();
        entity.ownerId = account.owner().value();
        entity.currency = account.currency().getCurrencyCode();
        entity.openedAt = account.openedAt();
        entity.apply(account);
        return entity;
    }

    void apply(Account account) {
        status = account.status();
        balance = account.balance().amount();
        heldBalance = account.heldBalance().amount();
        lastSequence = account.lastSequence();
    }

    Account toDomain() {
        Currency accountCurrency = Currency.getInstance(currency);
        return Account.restore(
                new AccountId(id),
                new AccountNumber(number),
                new OwnerId(ownerId),
                accountCurrency,
                openedAt,
                status,
                new Money(balance, accountCurrency),
                new Money(heldBalance, accountCurrency),
                lastSequence);
    }
}

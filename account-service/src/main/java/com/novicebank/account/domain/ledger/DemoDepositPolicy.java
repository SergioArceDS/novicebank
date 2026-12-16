package com.novicebank.account.domain.ledger;

import com.novicebank.account.domain.account.Account;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.AccountPosting;
import com.novicebank.account.domain.money.Money;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

public final class DemoDepositPolicy {

    static final String DESCRIPTION = "Demo deposit";

    private final BigDecimal maxAmount;
    private final int maxPerDay;

    public DemoDepositPolicy(BigDecimal maxAmount, int maxPerDay) {
        Objects.requireNonNull(maxAmount, "maxAmount");
        if (maxAmount.signum() <= 0) {
            throw new IllegalArgumentException("The maximum demo deposit must be positive");
        }
        if (maxPerDay < 1) {
            throw new IllegalArgumentException("At least one demo deposit per day must be allowed");
        }
        this.maxAmount = maxAmount;
        this.maxPerDay = maxPerDay;
    }

    public boolean exceedsMaxAmount(BigDecimal amount) {
        return amount.compareTo(maxAmount) > 0;
    }

    public BigDecimal maxAmount() {
        return maxAmount;
    }

    public LedgerTransaction deposit(Account account, AccountId fundingAccount, Money amount, long depositsToday,
                                     Instant postedAt) {
        if (exceedsMaxAmount(amount.amount())) {
            throw new IllegalArgumentException("Demo deposits cannot exceed " + maxAmount.toPlainString());
        }
        account.ensureCanReceive(amount.currency().getCurrencyCode());
        if (depositsToday >= maxPerDay) {
            throw new DemoDepositLimitReachedException(maxPerDay);
        }
        AccountPosting posting = account.credit(amount);
        return LedgerTransaction.post(TransactionType.DEMO_DEPOSIT, DESCRIPTION, postedAt, List.of(
                LedgerEntry.forSystemAccount(fundingAccount, EntryType.DEMO_DEPOSIT, Direction.DEBIT, amount),
                LedgerEntry.forCustomerAccount(account.id(), EntryType.DEMO_DEPOSIT, Direction.CREDIT, amount,
                        posting, null)));
    }
}

package com.novicebank.account.domain.transfer;

import com.novicebank.account.domain.account.Account;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.AccountPosting;
import com.novicebank.account.domain.account.AccountStatus;
import com.novicebank.account.domain.hold.FundHold;
import com.novicebank.account.domain.ledger.Counterparty;
import com.novicebank.account.domain.ledger.Direction;
import com.novicebank.account.domain.ledger.EntryType;
import com.novicebank.account.domain.ledger.LedgerEntry;
import com.novicebank.account.domain.ledger.LedgerTransaction;
import com.novicebank.account.domain.ledger.TransactionType;
import com.novicebank.account.domain.money.Money;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public final class InterbankTransferPolicy {

    static final String DEFAULT_DESCRIPTION = "Interbank transfer";

    public Optional<TransferRejectionReason> evaluate(@Nullable Account source, BigDecimal amount, String currency) {
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currency, "currency");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("A transfer amount must be positive");
        }
        if (source == null) {
            return Optional.of(TransferRejectionReason.SOURCE_ACCOUNT_NOT_FOUND);
        }
        if (source.status() != AccountStatus.ACTIVE) {
            return Optional.of(TransferRejectionReason.ACCOUNT_NOT_ACTIVE);
        }
        if (!source.currency().getCurrencyCode().equals(currency)) {
            return Optional.of(TransferRejectionReason.CURRENCY_MISMATCH);
        }
        if (new Money(amount, source.currency()).isGreaterThan(source.availableBalance())) {
            return Optional.of(TransferRejectionReason.INSUFFICIENT_FUNDS);
        }
        return Optional.empty();
    }

    public FundHold reserve(Account source, UUID transferId, BigDecimal amount, String currency, Instant reservedAt) {
        evaluate(source, amount, currency).ifPresent(reason -> {
            throw new IllegalStateException("The funds cannot be reserved: " + reason);
        });
        Money money = new Money(amount, source.currency());
        source.placeHold(money);
        return FundHold.place(transferId, source.id(), money, reservedAt);
    }

    public LedgerTransaction capture(FundHold hold, Account source, AccountId clearingAccount,
                                     @Nullable String description, Counterparty.External counterparty,
                                     Instant postedAt) {
        requireActiveHoldOf(hold, source);
        Objects.requireNonNull(counterparty, "counterparty");
        Money amount = hold.amount();
        AccountPosting debit = source.captureHold(amount);
        LedgerTransaction transaction = LedgerTransaction.postForTransfer(TransactionType.INTERBANK_TRANSFER,
                hold.transferId(), description == null || description.isBlank() ? DEFAULT_DESCRIPTION : description,
                postedAt, List.of(
                        LedgerEntry.forCustomerAccount(source.id(), EntryType.TRANSFER_OUT, Direction.DEBIT, amount,
                                debit, counterparty),
                        LedgerEntry.forSystemAccount(clearingAccount, EntryType.TRANSFER_IN, Direction.CREDIT,
                                amount)));
        hold.capture(transaction.id(), postedAt);
        return transaction;
    }

    public void release(FundHold hold, Account source, Instant releasedAt) {
        requireActiveHoldOf(hold, source);
        source.releaseHold(hold.amount());
        hold.release(releasedAt);
    }

    private static void requireActiveHoldOf(FundHold hold, Account source) {
        Objects.requireNonNull(hold, "hold");
        Objects.requireNonNull(source, "source");
        if (!hold.accountId().equals(source.id())) {
            throw new IllegalArgumentException("Hold " + hold.id().value() + " belongs to another account");
        }
        if (!hold.isActive()) {
            throw new IllegalStateException("Hold " + hold.id().value() + " is already " + hold.status());
        }
    }
}

package com.novicebank.account.domain.transfer;

import com.novicebank.account.domain.account.Account;
import com.novicebank.account.domain.account.AccountPosting;
import com.novicebank.account.domain.account.AccountStatus;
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

public final class InternalTransferPolicy {

    static final String DEFAULT_DESCRIPTION = "Internal transfer";

    public Optional<TransferRejectionReason> evaluate(@Nullable Account source, @Nullable Account destination,
                                                      BigDecimal amount, String currency) {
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
        if (destination == null || destination.status() != AccountStatus.ACTIVE) {
            return Optional.of(TransferRejectionReason.DESTINATION_ACCOUNT_NOT_FOUND);
        }
        if (source.id().equals(destination.id())) {
            return Optional.of(TransferRejectionReason.SAME_ACCOUNT);
        }
        if (!source.currency().getCurrencyCode().equals(currency) || !source.currency().equals(destination.currency())) {
            return Optional.of(TransferRejectionReason.CURRENCY_MISMATCH);
        }
        if (new Money(amount, source.currency()).isGreaterThan(source.availableBalance())) {
            return Optional.of(TransferRejectionReason.INSUFFICIENT_FUNDS);
        }
        return Optional.empty();
    }

    public LedgerTransaction post(Account source, Account destination, BigDecimal amount, String currency,
                                  UUID transferId, @Nullable String description, Instant postedAt) {
        evaluate(source, destination, amount, currency).ifPresent(reason -> {
            throw new IllegalStateException("The transfer cannot be posted: " + reason);
        });
        Money money = new Money(amount, source.currency());
        AccountPosting debit = source.debit(money);
        AccountPosting credit = destination.credit(money);
        return LedgerTransaction.postForTransfer(TransactionType.INTERNAL_TRANSFER, transferId,
                description == null || description.isBlank() ? DEFAULT_DESCRIPTION : description, postedAt, List.of(
                        LedgerEntry.forCustomerAccount(source.id(), EntryType.TRANSFER_OUT, Direction.DEBIT, money,
                                debit, new Counterparty.Internal(destination.number())),
                        LedgerEntry.forCustomerAccount(destination.id(), EntryType.TRANSFER_IN, Direction.CREDIT,
                                money, credit, new Counterparty.Internal(source.number()))));
    }
}

package com.novicebank.account.domain.ledger;

import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.AccountNumber;
import com.novicebank.account.domain.account.AccountPosting;
import com.novicebank.account.domain.money.Money;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

public record LedgerEntry(
        LedgerEntryId id,
        AccountId accountId,
        EntryType type,
        Direction direction,
        Money amount,
        @Nullable Long sequence,
        @Nullable Money balanceAfter,
        @Nullable AccountNumber counterparty) {

    public LedgerEntry {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(amount, "amount");
        if (!amount.isPositive()) {
            throw new IllegalArgumentException("Entry amounts must be positive; the direction carries the sign");
        }
        if ((sequence == null) != (balanceAfter == null)) {
            throw new IllegalArgumentException("Sequence and balance after must be both present or both absent");
        }
    }

    public static LedgerEntry forCustomerAccount(AccountId accountId, EntryType type, Direction direction, Money amount,
                                                 AccountPosting posting, @Nullable AccountNumber counterparty) {
        return new LedgerEntry(LedgerEntryId.newId(), accountId, type, direction, amount,
                posting.sequence(), posting.balanceAfter(), counterparty);
    }

    public static LedgerEntry forSystemAccount(AccountId accountId, EntryType type, Direction direction, Money amount) {
        return new LedgerEntry(LedgerEntryId.newId(), accountId, type, direction, amount, null, null, null);
    }

    public Money signedAmount() {
        return direction == Direction.CREDIT ? amount : Money.zero(amount.currency()).minus(amount);
    }
}

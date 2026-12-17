package com.novicebank.account.domain.ledger;

import com.novicebank.account.domain.money.Money;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record LedgerTransaction(
        LedgerTransactionId id,
        TransactionType type,
        String description,
        @Nullable UUID transferId,
        Instant postedAt,
        List<LedgerEntry> entries) {

    public static final int MAX_DESCRIPTION_LENGTH = 140;

    public LedgerTransaction {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(postedAt, "postedAt");
        if (description.isBlank() || description.length() > MAX_DESCRIPTION_LENGTH) {
            throw new IllegalArgumentException("Description must have between 1 and " + MAX_DESCRIPTION_LENGTH + " characters");
        }
        entries = List.copyOf(entries);
        if (entries.size() < 2) {
            throw new IllegalArgumentException("A ledger transaction needs at least two entries");
        }
        Money total = Money.zero(entries.getFirst().amount().currency());
        for (LedgerEntry entry : entries) {
            total = total.plus(entry.signedAmount());
        }
        if (total.amount().signum() != 0) {
            throw new IllegalArgumentException("Ledger entries must balance to zero, but they add up to " + total);
        }
    }

    public static LedgerTransaction post(TransactionType type, String description, Instant postedAt,
                                         List<LedgerEntry> entries) {
        return new LedgerTransaction(LedgerTransactionId.newId(), type, description, null, postedAt, entries);
    }

    public static LedgerTransaction postForTransfer(TransactionType type, UUID transferId, String description,
                                                    Instant postedAt, List<LedgerEntry> entries) {
        Objects.requireNonNull(transferId, "transferId");
        return new LedgerTransaction(LedgerTransactionId.newId(), type, description, transferId, postedAt, entries);
    }
}

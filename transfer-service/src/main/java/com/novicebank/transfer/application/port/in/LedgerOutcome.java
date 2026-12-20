package com.novicebank.transfer.application.port.in;

import com.novicebank.transfer.domain.transfer.CreditedAccount;
import com.novicebank.transfer.domain.transfer.TransferId;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record LedgerOutcome(UUID messageId, Kind kind, TransferId transferId, @Nullable String rejectionReason,
                            @Nullable CreditedAccount creditedAccount, Instant occurredAt) {

    public enum Kind {
        POSTED,
        REJECTED,
        FUNDS_RESERVED,
        FUNDS_CAPTURED,
        FUNDS_RELEASED
    }

    public LedgerOutcome {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        if ((kind == Kind.REJECTED) != (rejectionReason != null)) {
            throw new IllegalArgumentException("Only a rejected outcome carries a reason");
        }
        if ((kind == Kind.POSTED) != (creditedAccount != null)) {
            throw new IllegalArgumentException("Only a posted outcome carries the credited account");
        }
    }

    public static LedgerOutcome of(UUID messageId, Kind kind, TransferId transferId, Instant occurredAt) {
        return new LedgerOutcome(messageId, kind, transferId, null, null, occurredAt);
    }

    public static LedgerOutcome posted(UUID messageId, TransferId transferId, CreditedAccount creditedAccount,
                                       Instant occurredAt) {
        return new LedgerOutcome(messageId, Kind.POSTED, transferId, null, creditedAccount, occurredAt);
    }

    public static LedgerOutcome rejected(UUID messageId, TransferId transferId, String reason, Instant occurredAt) {
        return new LedgerOutcome(messageId, Kind.REJECTED, transferId, reason, null, occurredAt);
    }
}

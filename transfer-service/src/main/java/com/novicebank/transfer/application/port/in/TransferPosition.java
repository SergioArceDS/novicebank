package com.novicebank.transfer.application.port.in;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record TransferPosition(Instant createdAt, UUID id) {

    public TransferPosition {
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(id, "id");
    }

    public static TransferPosition of(TransferView transfer) {
        return new TransferPosition(transfer.createdAt(), transfer.id());
    }
}

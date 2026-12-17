package com.novicebank.transfer.application.port.in;

import com.novicebank.transfer.domain.transfer.CustomerId;
import com.novicebank.transfer.domain.transfer.TransferStatus;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

public record TransferHistoryRequest(
        CustomerId initiator,
        int limit,
        @Nullable TransferPosition after,
        @Nullable TransferStatus status) {

    public TransferHistoryRequest {
        Objects.requireNonNull(initiator, "initiator");
    }
}

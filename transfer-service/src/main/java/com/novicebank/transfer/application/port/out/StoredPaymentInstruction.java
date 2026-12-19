package com.novicebank.transfer.application.port.out;

import com.novicebank.transfer.domain.transfer.PaymentInstruction;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

public record StoredPaymentInstruction(PaymentInstruction instruction, @Nullable String traceparent) {

    public StoredPaymentInstruction {
        Objects.requireNonNull(instruction, "instruction");
    }
}

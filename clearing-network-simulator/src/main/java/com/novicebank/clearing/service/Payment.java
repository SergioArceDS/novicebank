package com.novicebank.clearing.service;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

public record Payment(PaymentInstruction instruction, PaymentStatus status, @Nullable RejectionReason reason,
                      @Nullable Instant processedAt) {

    static Payment accepted(PaymentInstruction instruction, Instant now) {
        return new Payment(instruction, PaymentStatus.ACCEPTED, null, now);
    }

    static Payment rejected(PaymentInstruction instruction, RejectionReason reason, Instant now) {
        return new Payment(instruction, PaymentStatus.REJECTED, reason, now);
    }

    static Payment processing(PaymentInstruction instruction) {
        return new Payment(instruction, PaymentStatus.PROCESSING, null, null);
    }

    public UUID reference() {
        return instruction.reference();
    }

    boolean isSettled() {
        return status != PaymentStatus.PROCESSING;
    }
}

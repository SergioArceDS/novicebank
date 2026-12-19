package com.novicebank.clearing.web;

import com.novicebank.clearing.service.Payment;
import com.novicebank.clearing.service.PaymentStatus;
import com.novicebank.clearing.service.RejectionReason;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

record PaymentResponse(UUID reference, PaymentStatus status, @Nullable RejectionReason reason,
                       @Nullable Instant processedAt) {

    static PaymentResponse from(Payment payment) {
        return new PaymentResponse(payment.reference(), payment.status(), payment.reason(), payment.processedAt());
    }
}

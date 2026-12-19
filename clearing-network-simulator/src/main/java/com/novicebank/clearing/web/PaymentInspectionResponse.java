package com.novicebank.clearing.web;

import com.novicebank.clearing.service.Payment;
import com.novicebank.clearing.service.PaymentInspection;
import com.novicebank.clearing.service.PaymentStatus;
import com.novicebank.clearing.service.RejectionReason;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

record PaymentInspectionResponse(UUID reference, int deliveries, @Nullable PaymentStatus status,
                                 @Nullable RejectionReason reason, @Nullable Instant processedAt) {

    static PaymentInspectionResponse from(PaymentInspection inspection) {
        Payment payment = inspection.payment();
        return payment == null
                ? new PaymentInspectionResponse(inspection.reference(), inspection.deliveries(), null, null, null)
                : new PaymentInspectionResponse(inspection.reference(), inspection.deliveries(), payment.status(),
                        payment.reason(), payment.processedAt());
    }
}

package com.novicebank.clearing.web;

import com.novicebank.clearing.service.PaymentStatus;
import com.novicebank.clearing.service.RejectionReason;
import jakarta.validation.constraints.NotNull;
import org.jspecify.annotations.Nullable;

record SettlementRequest(@NotNull PaymentStatus status, @Nullable RejectionReason reason) {
}

package com.novicebank.transfer.infrastructure.out.http;

import org.jspecify.annotations.Nullable;

record NetworkPaymentResponse(@Nullable String reference, @Nullable String status, @Nullable String reason) {
}

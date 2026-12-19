package com.novicebank.clearing.service;

import org.jspecify.annotations.Nullable;

import java.util.UUID;

public record PaymentInspection(UUID reference, int deliveries, @Nullable Payment payment) {
}

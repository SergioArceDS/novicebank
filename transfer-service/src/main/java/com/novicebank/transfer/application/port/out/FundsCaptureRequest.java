package com.novicebank.transfer.application.port.out;

import org.jspecify.annotations.Nullable;

import java.util.UUID;

public record FundsCaptureRequest(
        UUID transferId,
        @Nullable String description,
        String counterpartyBankCode,
        String counterpartyAccountNumberMasked) {
}

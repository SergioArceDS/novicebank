package com.novicebank.transfer.infrastructure.out.messaging;

record CaptureFundsPayload(
        String transferId,
        String description,
        String counterpartyBankCode,
        String counterpartyAccountNumberMasked) {
}

package com.novicebank.transfer.infrastructure.out.messaging;

record ReserveFundsPayload(
        String transferId,
        String initiatorId,
        String sourceAccountId,
        String amount,
        String currency) {
}

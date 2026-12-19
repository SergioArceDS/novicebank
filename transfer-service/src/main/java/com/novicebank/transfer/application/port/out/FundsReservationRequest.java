package com.novicebank.transfer.application.port.out;

import java.util.UUID;

public record FundsReservationRequest(
        UUID transferId,
        String initiatorId,
        UUID sourceAccountId,
        String amount,
        String currency) {
}

package com.novicebank.account.application.port.out;

import java.util.UUID;

public record LedgerCommandRejectedEvent(UUID transferId, String commandType, String reason) {
}

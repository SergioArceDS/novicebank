package com.novicebank.account.application.exception;

import java.util.UUID;

public class InconsistentLedgerCommandException extends RuntimeException {

    private final String commandType;
    private final UUID transferId;

    public InconsistentLedgerCommandException(String commandType, UUID transferId, String message) {
        super(commandType + " for transfer " + transferId + " is inconsistent: " + message);
        this.commandType = commandType;
        this.transferId = transferId;
    }

    public String commandType() {
        return commandType;
    }

    public UUID transferId() {
        return transferId;
    }
}

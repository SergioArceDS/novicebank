package com.novicebank.transfer.application.port.out;

public interface LedgerCommands {

    void postInternalTransfer(InternalTransferPostingRequest request);
}

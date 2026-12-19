package com.novicebank.transfer.application.port.out;

import java.util.UUID;

public interface LedgerCommands {

    void postInternalTransfer(InternalTransferPostingRequest request);

    void reserveFunds(FundsReservationRequest request);

    void captureFunds(FundsCaptureRequest request);

    void releaseFunds(UUID transferId);
}

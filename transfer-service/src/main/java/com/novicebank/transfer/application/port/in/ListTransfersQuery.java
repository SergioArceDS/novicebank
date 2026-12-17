package com.novicebank.transfer.application.port.in;

public interface ListTransfersQuery {

    TransferHistoryPage listTransfers(TransferHistoryRequest request);
}

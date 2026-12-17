package com.novicebank.transfer.application.port.in;

import com.novicebank.transfer.domain.transfer.CustomerId;
import com.novicebank.transfer.domain.transfer.TransferId;

public interface GetTransferQuery {

    TransferView getTransfer(CustomerId initiator, TransferId id);
}

package com.novicebank.transfer.domain.transfer;

import com.novicebank.transfer.domain.shared.ResourceNotFoundException;

public class TransferNotFoundException extends ResourceNotFoundException {

    public TransferNotFoundException() {
        super("TRANSFER_NOT_FOUND", "The transfer does not exist.");
    }
}

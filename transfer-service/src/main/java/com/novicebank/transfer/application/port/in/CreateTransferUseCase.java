package com.novicebank.transfer.application.port.in;

public interface CreateTransferUseCase {

    IdempotentResult<TransferView> create(CreateTransferCommand command);
}

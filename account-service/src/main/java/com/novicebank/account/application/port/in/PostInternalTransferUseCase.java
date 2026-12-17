package com.novicebank.account.application.port.in;

public interface PostInternalTransferUseCase {

    void post(PostInternalTransferCommand command);
}

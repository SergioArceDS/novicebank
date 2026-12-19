package com.novicebank.account.application.port.in;

public interface ReleaseFundsUseCase {

    void release(ReleaseFundsCommand command);
}

package com.novicebank.account.application.port.in;

public interface MakeDemoDepositUseCase {

    IdempotentResult<DemoDepositView> deposit(MakeDemoDepositCommand command);
}

package com.novicebank.account.application.port.in;

public interface OpenAccountUseCase {

    IdempotentResult<AccountView> open(OpenAccountCommand command);
}

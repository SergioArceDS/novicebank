package com.novicebank.account.application.port.in;

import com.novicebank.account.domain.account.OwnerId;

public interface IdempotentCommand {

    IdempotencyKey idempotencyKey();

    OwnerId owner();

    String fingerprint();
}

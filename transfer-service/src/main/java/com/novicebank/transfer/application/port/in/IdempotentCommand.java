package com.novicebank.transfer.application.port.in;

import com.novicebank.transfer.domain.transfer.CustomerId;

public interface IdempotentCommand {

    IdempotencyKey idempotencyKey();

    CustomerId owner();

    String fingerprint();
}

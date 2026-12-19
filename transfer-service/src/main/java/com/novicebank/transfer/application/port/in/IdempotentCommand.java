package com.novicebank.transfer.application.port.in;

public interface IdempotentCommand {

    IdempotencyKey idempotencyKey();

    String ownerId();

    String fingerprint();
}

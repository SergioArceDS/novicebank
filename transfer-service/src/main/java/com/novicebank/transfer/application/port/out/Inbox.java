package com.novicebank.transfer.application.port.out;

import java.time.Instant;
import java.util.UUID;

public interface Inbox {

    boolean tryRecord(UUID messageId, String type, Instant receivedAt);
}

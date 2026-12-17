package com.novicebank.account.infrastructure.out.messaging;

import java.time.Instant;
import java.util.UUID;

record MessageEnvelope(UUID messageId, String type, int schemaVersion, Instant occurredAt, Object payload) {
}

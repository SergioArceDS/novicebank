package com.novicebank.transfer.application.port.in;

import java.time.Duration;

public interface PurgeExpiredIdempotencyRecordsUseCase {

    int purgeOlderThan(Duration retention);
}

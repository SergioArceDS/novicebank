package com.novicebank.transfer.application.port.out;

import java.time.Instant;
import java.util.Optional;

public interface IdempotencyStore {

    <T> Optional<StoredIdempotentResult<T>> find(IdempotencyClaim claim, Class<T> resultType);

    boolean tryClaim(IdempotencyClaim claim);

    void complete(IdempotencyClaim claim, Object result);

    int deleteCreatedBefore(Instant threshold);
}

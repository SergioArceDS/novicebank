package com.novicebank.account.application.port.out;

import java.time.Instant;

public interface IdempotencyStore {

    boolean tryClaim(IdempotencyClaim claim);

    <T> StoredIdempotentResult<T> load(IdempotencyClaim claim, Class<T> resultType);

    void complete(IdempotencyClaim claim, Object result);

    int deleteCreatedBefore(Instant threshold);
}

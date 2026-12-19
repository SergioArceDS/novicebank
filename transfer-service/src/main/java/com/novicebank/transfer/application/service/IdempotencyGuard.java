package com.novicebank.transfer.application.service;

import com.novicebank.transfer.application.exception.IdempotencyKeyReusedException;
import com.novicebank.transfer.application.port.in.IdempotentCommand;
import com.novicebank.transfer.application.port.in.IdempotentResult;
import com.novicebank.transfer.application.port.out.IdempotencyClaim;
import com.novicebank.transfer.application.port.out.IdempotencyStore;
import com.novicebank.transfer.application.port.out.StoredIdempotentResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.Optional;
import java.util.function.Supplier;

@Component
class IdempotencyGuard {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyGuard.class);

    private final IdempotencyStore store;
    private final Clock clock;

    IdempotencyGuard(IdempotencyStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    <T> Optional<IdempotentResult<T>> previousResult(IdempotentOperation operation, IdempotentCommand command,
                                                     Class<T> resultType) {
        IdempotencyClaim claim = claimFor(operation, command);
        return store.find(claim, resultType).map(stored -> replay(operation, claim, stored));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    <T> IdempotentResult<T> execute(IdempotentOperation operation, IdempotentCommand command, Class<T> resultType,
                                    Supplier<T> action) {
        IdempotencyClaim claim = claimFor(operation, command);
        if (store.tryClaim(claim)) {
            T result = action.get();
            store.complete(claim, result);
            return IdempotentResult.executed(result);
        }
        return replay(operation, claim, store.find(claim, resultType).orElseThrow());
    }

    private <T> IdempotentResult<T> replay(IdempotentOperation operation, IdempotencyClaim claim,
                                           StoredIdempotentResult<T> stored) {
        if (!stored.requestHash().equals(claim.requestHash())) {
            throw new IdempotencyKeyReusedException();
        }
        log.debug("Replayed the stored result of a previous {} request", operation);
        return IdempotentResult.replayed(stored.result());
    }

    private IdempotencyClaim claimFor(IdempotentOperation operation, IdempotentCommand command) {
        return new IdempotencyClaim(command.ownerId(), operation.name(), command.idempotencyKey(),
                sha256(operation.name() + "|" + command.fingerprint()), clock.instant());
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java platform", e);
        }
    }
}

package com.novicebank.transfer.domain.transfer;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Objects;

public record NetworkProgress(@Nullable Instant nextAttemptAt, @Nullable Instant reconciliationDeadline, int queries,
                              @Nullable Instant lastQueriedAt, @Nullable String lastAnswer) {

    public static final int MAX_ANSWER_LENGTH = 30;
    public static final NetworkProgress NONE = new NetworkProgress(null, null, 0, null, null);

    public NetworkProgress {
        if (queries < 0) {
            throw new IllegalArgumentException("The number of network queries cannot be negative");
        }
        if ((queries == 0) != (lastQueriedAt == null)) {
            throw new IllegalArgumentException("Only a queried transfer has the date of its last query");
        }
        if (lastAnswer != null && (lastAnswer.isBlank() || lastAnswer.length() > MAX_ANSWER_LENGTH)) {
            throw new IllegalArgumentException("A network answer must have between 1 and " + MAX_ANSWER_LENGTH
                    + " characters");
        }
    }

    NetworkProgress withNextAttemptAt(@Nullable Instant at) {
        return new NetworkProgress(at, reconciliationDeadline, queries, lastQueriedAt, lastAnswer);
    }

    NetworkProgress reconcilingUntil(Instant firstQueryAt, Instant deadline) {
        Objects.requireNonNull(firstQueryAt, "firstQueryAt");
        Objects.requireNonNull(deadline, "deadline");
        return new NetworkProgress(firstQueryAt, deadline, queries, lastQueriedAt, lastAnswer);
    }

    NetworkProgress afterQuery(String answer, Instant at) {
        Objects.requireNonNull(answer, "answer");
        Objects.requireNonNull(at, "at");
        return new NetworkProgress(nextAttemptAt, reconciliationDeadline, queries + 1, at, answer);
    }
}

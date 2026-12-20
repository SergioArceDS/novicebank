package com.novicebank.notification.notice;

import java.util.Objects;

public sealed interface Recipient {

    record Reachable(String email) implements Recipient {

        public Reachable {
            Objects.requireNonNull(email, "email");
        }

        @Override
        public String toString() {
            return "Reachable[email=<redacted>]";
        }
    }

    record Unreachable(Reason reason) implements Recipient {

        public Unreachable {
            Objects.requireNonNull(reason, "reason");
        }
    }

    enum Reason {
        NOT_FOUND,
        NO_EMAIL,
        DISABLED
    }
}

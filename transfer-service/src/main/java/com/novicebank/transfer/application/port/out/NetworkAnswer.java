package com.novicebank.transfer.application.port.out;

import java.util.Objects;

public sealed interface NetworkAnswer {

    String label();

    record Accepted() implements NetworkAnswer {

        @Override
        public String label() {
            return "ACCEPTED";
        }
    }

    record Rejected(String rejectionReason, String networkReason) implements NetworkAnswer {

        public Rejected {
            Objects.requireNonNull(rejectionReason, "rejectionReason");
            Objects.requireNonNull(networkReason, "networkReason");
        }

        @Override
        public String label() {
            return "REJECTED";
        }
    }

    record Processing() implements NetworkAnswer {

        @Override
        public String label() {
            return "PROCESSING";
        }
    }

    record NotFound() implements NetworkAnswer {

        @Override
        public String label() {
            return "NOT_FOUND";
        }
    }

    record NoAnswer(String cause) implements NetworkAnswer {

        public NoAnswer {
            Objects.requireNonNull(cause, "cause");
        }

        @Override
        public String label() {
            return "NO_ANSWER";
        }
    }

    record NotProcessed(String cause) implements NetworkAnswer {

        public NotProcessed {
            Objects.requireNonNull(cause, "cause");
        }

        @Override
        public String label() {
            return "NOT_PROCESSED";
        }
    }
}

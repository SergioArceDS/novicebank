package com.novicebank.notification.notice;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

public sealed interface TransferEvent {

    UUID messageId();

    TransferFact fact();

    String messageType();

    List<NoticeDraft> notices();

    default @Nullable String rejectionReason() {
        return null;
    }

    record Completed(UUID messageId, TransferFact fact, String initiatorId, @Nullable String destinationOwnerId)
            implements TransferEvent {

        public static final String TYPE = "TransferCompleted";

        public Completed {
            Objects.requireNonNull(messageId, "messageId");
            Objects.requireNonNull(fact, "fact");
            CustomerIds.require(initiatorId, "initiatorId");
            boolean internal = fact.type() == TransferType.INTERNAL;
            if (internal != (destinationOwnerId != null)) {
                throw new IllegalArgumentException("Only internal transfers carry the destination owner");
            }
            if (destinationOwnerId != null) {
                CustomerIds.require(destinationOwnerId, "destinationOwnerId");
            }
        }

        @Override
        public String messageType() {
            return TYPE;
        }

        @Override
        public List<NoticeDraft> notices() {
            NoticeDraft sent = new NoticeDraft(NoticeType.TRANSFER_SENT, initiatorId);
            if (destinationOwnerId == null) {
                return List.of(sent);
            }
            return List.of(sent, new NoticeDraft(NoticeType.TRANSFER_RECEIVED, destinationOwnerId));
        }
    }

    record Rejected(UUID messageId, TransferFact fact, String initiatorId, String rejectionReason)
            implements TransferEvent {

        public static final String TYPE = "TransferRejected";

        private static final Pattern REASON = Pattern.compile("[A-Z][A-Z_]{0,59}");

        public Rejected {
            Objects.requireNonNull(messageId, "messageId");
            Objects.requireNonNull(fact, "fact");
            CustomerIds.require(initiatorId, "initiatorId");
            if (rejectionReason == null || !REASON.matcher(rejectionReason).matches()) {
                throw new IllegalArgumentException("The rejection reason is not a reason code");
            }
        }

        @Override
        public String messageType() {
            return TYPE;
        }

        @Override
        public List<NoticeDraft> notices() {
            return List.of(new NoticeDraft(NoticeType.TRANSFER_REJECTED, initiatorId));
        }
    }

    record UnderReview(UUID messageId, TransferFact fact, String initiatorId) implements TransferEvent {

        public static final String TYPE = "TransferUnderReview";

        public UnderReview {
            Objects.requireNonNull(messageId, "messageId");
            Objects.requireNonNull(fact, "fact");
            CustomerIds.require(initiatorId, "initiatorId");
            if (fact.type() != TransferType.INTERBANK) {
                throw new IllegalArgumentException("Only interbank transfers go to manual review");
            }
        }

        @Override
        public String messageType() {
            return TYPE;
        }

        @Override
        public List<NoticeDraft> notices() {
            return List.of(new NoticeDraft(NoticeType.TRANSFER_UNDER_REVIEW, initiatorId));
        }
    }
}

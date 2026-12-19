package com.novicebank.transfer.domain.transfer;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Currency;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public final class Transfer {

    public static final int MAX_DESCRIPTION_LENGTH = 140;
    public static final int MAX_REJECTION_REASON_LENGTH = 60;
    public static final String DISCARDED_BY_OPERATOR = "DISCARDED_BY_OPERATOR";

    private static final int AMOUNT_SCALE = 2;
    private static final Set<TransferStatus> AWAITING_NETWORK_ANSWER =
            EnumSet.of(TransferStatus.FUNDS_RESERVED, TransferStatus.CONFIRMATION_UNKNOWN);
    private static final Set<TransferStatus> RECONCILED =
            EnumSet.of(TransferStatus.CONFIRMATION_UNKNOWN, TransferStatus.MANUAL_REVIEW);
    private static final Set<TransferStatus> AFTER_OPERATOR_CONFIRMATION =
            EnumSet.of(TransferStatus.CAPTURING, TransferStatus.COMPLETED);
    private static final Set<TransferStatus> AFTER_OPERATOR_DISCARD =
            EnumSet.of(TransferStatus.RELEASING, TransferStatus.REJECTED);

    private final TransferId id;
    private final TransferType type;
    private final CustomerId initiator;
    private final UUID sourceAccountId;
    private final @Nullable BankCode destinationBankCode;
    private final String maskedDestinationAccountNumber;
    private final BigDecimal amount;
    private final Currency currency;
    private final @Nullable String description;
    private final Instant createdAt;
    private TransferStatus status;
    private Instant statusChangedAt;
    private @Nullable String rejectionReason;
    private @Nullable Instant completedAt;
    private NetworkProgress network;
    private @Nullable OperatorResolution resolution;

    private Transfer(TransferId id, TransferType type, CustomerId initiator, UUID sourceAccountId,
                     @Nullable BankCode destinationBankCode, String maskedDestinationAccountNumber, BigDecimal amount,
                     Currency currency, @Nullable String description, Instant createdAt, TransferStatus status,
                     Instant statusChangedAt, @Nullable String rejectionReason, @Nullable Instant completedAt,
                     NetworkProgress network, @Nullable OperatorResolution resolution) {
        this.id = Objects.requireNonNull(id, "id");
        this.type = Objects.requireNonNull(type, "type");
        this.initiator = Objects.requireNonNull(initiator, "initiator");
        this.sourceAccountId = Objects.requireNonNull(sourceAccountId, "sourceAccountId");
        this.destinationBankCode = destinationBankCode;
        this.maskedDestinationAccountNumber = Objects.requireNonNull(maskedDestinationAccountNumber,
                "maskedDestinationAccountNumber");
        this.amount = Objects.requireNonNull(amount, "amount");
        this.currency = Objects.requireNonNull(currency, "currency");
        this.description = description;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.status = Objects.requireNonNull(status, "status");
        this.statusChangedAt = Objects.requireNonNull(statusChangedAt, "statusChangedAt");
        this.rejectionReason = rejectionReason;
        this.completedAt = completedAt;
        this.network = Objects.requireNonNull(network, "network");
        this.resolution = resolution;
        if (AWAITING_NETWORK_ANSWER.contains(status) != (network.nextAttemptAt() != null)) {
            throw new IllegalArgumentException("Only a transfer awaiting the network has a next attempt");
        }
        if (RECONCILED.contains(status) && network.reconciliationDeadline() == null) {
            throw new IllegalArgumentException("A " + status + " transfer needs a reconciliation deadline");
        }
        if ((type == TransferType.INTERBANK) != (destinationBankCode != null)) {
            throw new IllegalArgumentException("Only an interbank transfer has a destination bank code");
        }
        if (type == TransferType.INTERNAL && !EnumSet.of(TransferStatus.PENDING, TransferStatus.COMPLETED,
                TransferStatus.REJECTED).contains(status)) {
            throw new IllegalArgumentException("An internal transfer cannot be " + status);
        }
        if (resolution != null && !resolutionMatches(resolution, type, status)) {
            throw new IllegalArgumentException("A " + type + " transfer that is " + status
                    + " cannot carry an operator decision to " + resolution.decision());
        }
    }

    public static Transfer request(TransferId id, CustomerId initiator, UUID sourceAccountId,
                                   TransferDestination destination, BigDecimal amount, Currency currency,
                                   @Nullable String description, Instant now) {
        return new Transfer(id, destination.type(), initiator, sourceAccountId, destination.bankCode(),
                destination.maskedAccountNumber(), validAmount(amount), currency, validDescription(description), now,
                TransferStatus.PENDING, now, null, null, NetworkProgress.NONE, null);
    }

    public static Transfer restore(TransferId id, TransferType type, CustomerId initiator, UUID sourceAccountId,
                                   @Nullable BankCode destinationBankCode, String maskedDestinationAccountNumber,
                                   BigDecimal amount, Currency currency, @Nullable String description,
                                   Instant createdAt, TransferStatus status, Instant statusChangedAt,
                                   @Nullable String rejectionReason, @Nullable Instant completedAt,
                                   NetworkProgress network, @Nullable OperatorResolution resolution) {
        return new Transfer(id, type, initiator, sourceAccountId, destinationBankCode, maskedDestinationAccountNumber,
                amount, currency, description, createdAt, status, statusChangedAt, rejectionReason, completedAt,
                network, resolution);
    }

    public boolean markPosted(Instant at) {
        return type == TransferType.INTERNAL && moveTo(TransferStatus.COMPLETED, at, TransferStatus.PENDING);
    }

    public boolean reject(String reason, Instant at) {
        String validReason = validRejectionReason(reason);
        if (!moveTo(TransferStatus.REJECTED, at, TransferStatus.PENDING)) {
            return false;
        }
        rejectionReason = validReason;
        return true;
    }

    public boolean markFundsReserved(Instant at, Instant dispatchFrom) {
        Objects.requireNonNull(dispatchFrom, "dispatchFrom");
        if (type != TransferType.INTERBANK || !moveTo(TransferStatus.FUNDS_RESERVED, at, TransferStatus.PENDING)) {
            return false;
        }
        network = network.withNextAttemptAt(dispatchFrom);
        return true;
    }

    public boolean postponeDispatch(Instant nextAttemptAt) {
        Objects.requireNonNull(nextAttemptAt, "nextAttemptAt");
        if (status != TransferStatus.FUNDS_RESERVED) {
            return false;
        }
        network = network.withNextAttemptAt(nextAttemptAt);
        return true;
    }

    public boolean acceptByNetwork(Instant at) {
        if (!moveTo(TransferStatus.CAPTURING, at, AWAITING_NETWORK_ANSWER)) {
            return false;
        }
        network = network.withNextAttemptAt(null);
        return true;
    }

    public boolean rejectByNetwork(String reason, Instant at) {
        if (!release(validRejectionReason(reason), at, AWAITING_NETWORK_ANSWER)) {
            return false;
        }
        network = network.withNextAttemptAt(null);
        return true;
    }

    public boolean markConfirmationUnknown(Instant at, NetworkRetryPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        if (!moveTo(TransferStatus.CONFIRMATION_UNKNOWN, at, TransferStatus.FUNDS_RESERVED)) {
            return false;
        }
        network = network.reconcilingUntil(policy.firstQueryAt(at), policy.reconciliationDeadline(at));
        return true;
    }

    public boolean recordNetworkQuery(String answer, Instant at) {
        if (status != TransferStatus.CONFIRMATION_UNKNOWN) {
            return false;
        }
        network = network.afterQuery(answer, at);
        return true;
    }

    public boolean scheduleNextQuery(NetworkRetryPolicy policy, Instant now, double jitter) {
        Objects.requireNonNull(policy, "policy");
        if (status != TransferStatus.CONFIRMATION_UNKNOWN) {
            return false;
        }
        network = network.withNextAttemptAt(policy.nextQueryAt(now, Math.max(network.queries(), 1), jitter,
                Objects.requireNonNull(network.reconciliationDeadline())));
        return true;
    }

    public boolean reconciliationExpired(Instant now) {
        Instant deadline = network.reconciliationDeadline();
        return status == TransferStatus.CONFIRMATION_UNKNOWN && deadline != null && !now.isBefore(deadline);
    }

    public boolean escalateToManualReview(Instant at) {
        if (!moveTo(TransferStatus.MANUAL_REVIEW, at, TransferStatus.CONFIRMATION_UNKNOWN)) {
            return false;
        }
        network = network.withNextAttemptAt(null);
        return true;
    }

    public boolean resolveByOperator(OperatorResolution operatorResolution) {
        Objects.requireNonNull(operatorResolution, "operatorResolution");
        Instant at = operatorResolution.resolvedAt();
        boolean resolved = switch (operatorResolution.decision()) {
            case CONFIRM -> moveTo(TransferStatus.CAPTURING, at, TransferStatus.MANUAL_REVIEW);
            case DISCARD -> release(DISCARDED_BY_OPERATOR, at, EnumSet.of(TransferStatus.MANUAL_REVIEW));
        };
        if (resolved) {
            resolution = operatorResolution;
        }
        return resolved;
    }

    public boolean markFundsCaptured(Instant at) {
        return moveTo(TransferStatus.COMPLETED, at, TransferStatus.CAPTURING);
    }

    public boolean markFundsReleased(Instant at) {
        return moveTo(TransferStatus.REJECTED, at, TransferStatus.RELEASING);
    }

    private boolean release(String reason, Instant at, Set<TransferStatus> from) {
        if (!moveTo(TransferStatus.RELEASING, at, from)) {
            return false;
        }
        rejectionReason = reason;
        return true;
    }

    private boolean moveTo(TransferStatus target, Instant at, TransferStatus from) {
        return moveTo(target, at, EnumSet.of(from));
    }

    private boolean moveTo(TransferStatus target, Instant at, Set<TransferStatus> from) {
        Objects.requireNonNull(at, "at");
        if (!from.contains(status)) {
            return false;
        }
        status = target;
        statusChangedAt = at;
        if (target.isFinal()) {
            completedAt = at;
        }
        return true;
    }

    private static boolean resolutionMatches(OperatorResolution resolution, TransferType type, TransferStatus status) {
        Set<TransferStatus> allowed = switch (resolution.decision()) {
            case CONFIRM -> AFTER_OPERATOR_CONFIRMATION;
            case DISCARD -> AFTER_OPERATOR_DISCARD;
        };
        return type == TransferType.INTERBANK && allowed.contains(status);
    }

    private static String validRejectionReason(String reason) {
        Objects.requireNonNull(reason, "reason");
        if (reason.isBlank() || reason.length() > MAX_REJECTION_REASON_LENGTH) {
            throw new IllegalArgumentException("A rejection reason must have between 1 and "
                    + MAX_REJECTION_REASON_LENGTH + " characters");
        }
        return reason;
    }

    private static BigDecimal validAmount(BigDecimal amount) {
        Objects.requireNonNull(amount, "amount");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("A transfer amount must be positive");
        }
        if (amount.stripTrailingZeros().scale() > AMOUNT_SCALE) {
            throw new IllegalArgumentException("A transfer amount cannot have more than two decimals");
        }
        return amount.setScale(AMOUNT_SCALE, RoundingMode.UNNECESSARY);
    }

    private static @Nullable String validDescription(@Nullable String description) {
        if (description != null && description.length() > MAX_DESCRIPTION_LENGTH) {
            throw new IllegalArgumentException("A description cannot exceed " + MAX_DESCRIPTION_LENGTH + " characters");
        }
        return description == null || description.isBlank() ? null : description;
    }

    public TransferId id() {
        return id;
    }

    public TransferType type() {
        return type;
    }

    public CustomerId initiator() {
        return initiator;
    }

    public UUID sourceAccountId() {
        return sourceAccountId;
    }

    public @Nullable BankCode destinationBankCode() {
        return destinationBankCode;
    }

    public String maskedDestinationAccountNumber() {
        return maskedDestinationAccountNumber;
    }

    public BigDecimal amount() {
        return amount;
    }

    public Currency currency() {
        return currency;
    }

    public @Nullable String description() {
        return description;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public TransferStatus status() {
        return status;
    }

    public Instant statusChangedAt() {
        return statusChangedAt;
    }

    public @Nullable String rejectionReason() {
        return rejectionReason;
    }

    public @Nullable Instant completedAt() {
        return completedAt;
    }

    public NetworkProgress network() {
        return network;
    }

    public @Nullable OperatorResolution resolution() {
        return resolution;
    }
}

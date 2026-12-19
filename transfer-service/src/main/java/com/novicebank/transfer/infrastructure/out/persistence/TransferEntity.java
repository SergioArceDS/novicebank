package com.novicebank.transfer.infrastructure.out.persistence;

import com.novicebank.transfer.domain.transfer.BankCode;
import com.novicebank.transfer.domain.transfer.CustomerId;
import com.novicebank.transfer.domain.transfer.NetworkProgress;
import com.novicebank.transfer.domain.transfer.OperatorId;
import com.novicebank.transfer.domain.transfer.OperatorResolution;
import com.novicebank.transfer.domain.transfer.ResolutionDecision;
import com.novicebank.transfer.domain.transfer.Transfer;
import com.novicebank.transfer.domain.transfer.TransferId;
import com.novicebank.transfer.domain.transfer.TransferStatus;
import com.novicebank.transfer.domain.transfer.TransferType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;

@Entity
@Table(name = "transfer")
class TransferEntity {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, updatable = false, length = 20)
    private TransferType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private TransferStatus status;

    @Column(name = "initiator_id", nullable = false, updatable = false)
    private String initiatorId;

    @Column(name = "source_account_id", nullable = false, updatable = false)
    private UUID sourceAccountId;

    @Column(name = "destination_bank_code", updatable = false, length = 8)
    private String destinationBankCode;

    @Column(name = "destination_account_number_masked", nullable = false, updatable = false, length = 20)
    private String destinationAccountNumberMasked;

    @Column(name = "amount", nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "description", updatable = false, length = 140)
    private String description;

    @Column(name = "rejection_reason", length = 60)
    private String rejectionReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "status_changed_at", nullable = false)
    private Instant statusChangedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "next_network_attempt_at")
    private Instant nextNetworkAttemptAt;

    @Column(name = "reconciliation_deadline")
    private Instant reconciliationDeadline;

    @Column(name = "network_queries", nullable = false)
    private int networkQueries;

    @Column(name = "last_network_query_at")
    private Instant lastNetworkQueryAt;

    @Column(name = "last_network_answer", length = 30)
    private String lastNetworkAnswer;

    @Column(name = "resolved_by")
    private String resolvedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "resolution_decision", length = 10)
    private ResolutionDecision resolutionDecision;

    @Column(name = "resolution_note", length = 500)
    private String resolutionNote;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    protected TransferEntity() {
    }

    static TransferEntity from(Transfer transfer) {
        TransferEntity entity = new TransferEntity();
        BankCode bankCode = transfer.destinationBankCode();
        entity.id = transfer.id().value();
        entity.type = transfer.type();
        entity.initiatorId = transfer.initiator().value();
        entity.sourceAccountId = transfer.sourceAccountId();
        entity.destinationBankCode = bankCode == null ? null : bankCode.value();
        entity.destinationAccountNumberMasked = transfer.maskedDestinationAccountNumber();
        entity.amount = transfer.amount();
        entity.currency = transfer.currency().getCurrencyCode();
        entity.description = transfer.description();
        entity.createdAt = transfer.createdAt();
        entity.apply(transfer);
        return entity;
    }

    void apply(Transfer transfer) {
        status = transfer.status();
        statusChangedAt = transfer.statusChangedAt();
        rejectionReason = transfer.rejectionReason();
        completedAt = transfer.completedAt();
        NetworkProgress network = transfer.network();
        nextNetworkAttemptAt = network.nextAttemptAt();
        reconciliationDeadline = network.reconciliationDeadline();
        networkQueries = network.queries();
        lastNetworkQueryAt = network.lastQueriedAt();
        lastNetworkAnswer = network.lastAnswer();
        OperatorResolution resolution = transfer.resolution();
        resolvedBy = resolution == null ? null : resolution.operator().value();
        resolutionDecision = resolution == null ? null : resolution.decision();
        resolutionNote = resolution == null ? null : resolution.note();
        resolvedAt = resolution == null ? null : resolution.resolvedAt();
    }

    private OperatorResolution resolution() {
        return resolvedBy == null ? null
                : new OperatorResolution(new OperatorId(resolvedBy), resolutionDecision, resolutionNote, resolvedAt);
    }

    Transfer toDomain() {
        return Transfer.restore(new TransferId(id), type, new CustomerId(initiatorId), sourceAccountId,
                destinationBankCode == null ? null : new BankCode(destinationBankCode), destinationAccountNumberMasked,
                amount, Currency.getInstance(currency), description, createdAt, status, statusChangedAt,
                rejectionReason, completedAt, new NetworkProgress(nextNetworkAttemptAt, reconciliationDeadline,
                        networkQueries, lastNetworkQueryAt, lastNetworkAnswer), resolution());
    }
}

package com.novicebank.transfer.infrastructure.out.persistence;

import com.novicebank.transfer.domain.transfer.CustomerId;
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
    @Column(name = "type", nullable = false, length = 20)
    private TransferType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private TransferStatus status;

    @Column(name = "initiator_id", nullable = false, updatable = false)
    private String initiatorId;

    @Column(name = "source_account_id", nullable = false, updatable = false)
    private UUID sourceAccountId;

    @Column(name = "destination_account_number_masked", nullable = false, updatable = false, length = 12)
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

    @Column(name = "completed_at")
    private Instant completedAt;

    protected TransferEntity() {
    }

    static TransferEntity from(Transfer transfer) {
        TransferEntity entity = new TransferEntity();
        entity.id = transfer.id().value();
        entity.type = transfer.type();
        entity.initiatorId = transfer.initiator().value();
        entity.sourceAccountId = transfer.sourceAccountId();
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
        rejectionReason = transfer.rejectionReason();
        completedAt = transfer.completedAt();
    }

    Transfer toDomain() {
        return Transfer.restore(new TransferId(id), type, new CustomerId(initiatorId), sourceAccountId,
                destinationAccountNumberMasked, amount, Currency.getInstance(currency), description, createdAt, status,
                rejectionReason, completedAt);
    }
}

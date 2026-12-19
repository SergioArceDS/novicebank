package com.novicebank.transfer.infrastructure.out.persistence;

import com.novicebank.transfer.application.port.out.StoredPaymentInstruction;
import com.novicebank.transfer.domain.transfer.ExternalAccountNumber;
import com.novicebank.transfer.domain.transfer.PaymentInstruction;
import com.novicebank.transfer.domain.transfer.TransferId;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payment_instruction")
class PaymentInstructionEntity {

    @Id
    @Column(name = "transfer_id")
    private UUID transferId;

    @Column(name = "beneficiary_account_number", nullable = false, updatable = false, length = 20)
    private String beneficiaryAccountNumber;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "traceparent", updatable = false, length = 55)
    private String traceparent;

    protected PaymentInstructionEntity() {
    }

    static PaymentInstructionEntity from(StoredPaymentInstruction stored) {
        PaymentInstruction instruction = stored.instruction();
        PaymentInstructionEntity entity = new PaymentInstructionEntity();
        entity.traceparent = stored.traceparent();
        entity.transferId = instruction.transferId().value();
        entity.beneficiaryAccountNumber = instruction.beneficiaryAccountNumber().value();
        entity.createdAt = instruction.createdAt();
        return entity;
    }

    StoredPaymentInstruction toStored() {
        return new StoredPaymentInstruction(new PaymentInstruction(new TransferId(transferId),
                new ExternalAccountNumber(beneficiaryAccountNumber), createdAt), traceparent);
    }

    @Override
    public String toString() {
        return "PaymentInstructionEntity[transferId=" + transferId + "]";
    }
}

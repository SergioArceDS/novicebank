package com.novicebank.transfer.application.port.out;

import com.novicebank.transfer.domain.transfer.TransferId;

import java.util.Optional;

public interface PaymentInstructionRepository {

    void add(StoredPaymentInstruction instruction);

    Optional<StoredPaymentInstruction> find(TransferId transferId);

    void deleteByTransferId(TransferId transferId);
}

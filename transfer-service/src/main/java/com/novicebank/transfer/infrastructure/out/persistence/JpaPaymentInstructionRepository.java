package com.novicebank.transfer.infrastructure.out.persistence;

import com.novicebank.transfer.application.port.out.PaymentInstructionRepository;
import com.novicebank.transfer.application.port.out.StoredPaymentInstruction;
import com.novicebank.transfer.domain.transfer.TransferId;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
class JpaPaymentInstructionRepository implements PaymentInstructionRepository {

    private final PaymentInstructionJpaRepository repository;
    private final EntityManager entityManager;

    JpaPaymentInstructionRepository(PaymentInstructionJpaRepository repository, EntityManager entityManager) {
        this.repository = repository;
        this.entityManager = entityManager;
    }

    @Override
    public void add(StoredPaymentInstruction instruction) {
        entityManager.persist(PaymentInstructionEntity.from(instruction));
    }

    @Override
    public Optional<StoredPaymentInstruction> find(TransferId transferId) {
        return repository.findById(transferId.value()).map(PaymentInstructionEntity::toStored);
    }

    @Override
    public void deleteByTransferId(TransferId transferId) {
        repository.deleteById(transferId.value());
    }
}

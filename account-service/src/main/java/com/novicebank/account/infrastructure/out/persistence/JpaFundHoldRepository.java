package com.novicebank.account.infrastructure.out.persistence;

import com.novicebank.account.application.port.out.FundHoldRepository;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.hold.FundHold;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
class JpaFundHoldRepository implements FundHoldRepository {

    private final FundHoldJpaRepository repository;
    private final EntityManager entityManager;

    JpaFundHoldRepository(FundHoldJpaRepository repository, EntityManager entityManager) {
        this.repository = repository;
        this.entityManager = entityManager;
    }

    @Override
    public void add(FundHold hold) {
        entityManager.persist(FundHoldEntity.from(hold));
    }

    @Override
    public void update(FundHold hold) {
        FundHoldEntity entity = entityManager.find(FundHoldEntity.class, hold.id().value());
        if (entity == null) {
            throw new IllegalStateException("Hold " + hold.id().value() + " does not exist");
        }
        entity.apply(hold);
    }

    @Override
    public Optional<FundHold> findByTransferId(UUID transferId) {
        return repository.findByTransferId(transferId).map(FundHoldEntity::toDomain);
    }

    @Override
    public Optional<FundHold> findByTransferIdForUpdate(UUID transferId) {
        return repository.findByTransferIdForUpdate(transferId).map(FundHoldEntity::toDomain);
    }

    @Override
    public Optional<AccountId> findAccountIdByTransferId(UUID transferId) {
        return repository.findAccountIdByTransferId(transferId).map(AccountId::new);
    }
}

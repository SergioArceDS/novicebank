package com.novicebank.transfer.infrastructure.out.persistence;

import com.novicebank.transfer.application.port.out.TransferRepository;
import com.novicebank.transfer.domain.transfer.Transfer;
import com.novicebank.transfer.domain.transfer.TransferId;
import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class JpaTransferRepository implements TransferRepository {

    private final TransferJpaRepository repository;
    private final EntityManager entityManager;
    private final JdbcClient jdbc;

    JpaTransferRepository(TransferJpaRepository repository, EntityManager entityManager, JdbcClient jdbc) {
        this.repository = repository;
        this.entityManager = entityManager;
        this.jdbc = jdbc;
    }

    @Override
    public void add(Transfer transfer) {
        entityManager.persist(TransferEntity.from(transfer));
    }

    @Override
    public Optional<Transfer> findForUpdate(TransferId id) {
        return repository.findByIdForUpdate(id.value()).map(TransferEntity::toDomain);
    }

    @Override
    public void update(Transfer transfer) {
        TransferEntity entity = entityManager.find(TransferEntity.class, transfer.id().value());
        if (entity == null) {
            throw new IllegalStateException("Transfer " + transfer.id().value() + " does not exist");
        }
        entity.apply(transfer);
    }

    @Override
    public long countPendingCreatedBefore(Instant threshold) {
        return jdbc.sql("SELECT count(*) FROM transfer WHERE status = 'PENDING' AND created_at < :threshold")
                .param("threshold", OffsetDateTime.ofInstant(threshold, ZoneOffset.UTC))
                .query(Long.class)
                .single();
    }

    @Override
    public List<UUID> findOldestPendingCreatedBefore(Instant threshold, int limit) {
        return jdbc.sql("""
                        SELECT id FROM transfer
                        WHERE status = 'PENDING' AND created_at < :threshold
                        ORDER BY created_at
                        LIMIT :limit
                        """)
                .param("threshold", OffsetDateTime.ofInstant(threshold, ZoneOffset.UTC))
                .param("limit", limit)
                .query(UUID.class)
                .list();
    }
}

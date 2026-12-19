package com.novicebank.transfer.infrastructure.out.persistence;

import com.novicebank.transfer.application.port.out.TransferRepository;
import com.novicebank.transfer.domain.transfer.Transfer;
import com.novicebank.transfer.domain.transfer.TransferId;
import com.novicebank.transfer.domain.transfer.TransferStatus;
import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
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
    public Optional<TransferStatus> findStatus(TransferId id) {
        return jdbc.sql("SELECT status FROM transfer WHERE id = :id")
                .param("id", id.value())
                .query((resultSet, rowNumber) -> TransferStatus.valueOf(resultSet.getString("status")))
                .optional();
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
    public List<Transfer> claimDue(TransferStatus status, Instant now, Instant leaseUntil, int limit) {
        List<UUID> claimed = jdbc.sql("""
                        UPDATE transfer SET next_network_attempt_at = :leaseUntil
                        WHERE id IN (
                            SELECT id FROM transfer
                            WHERE status = :status AND next_network_attempt_at <= :now
                            ORDER BY next_network_attempt_at
                            LIMIT :limit
                            FOR UPDATE SKIP LOCKED)
                        RETURNING id
                        """)
                .param("leaseUntil", utc(leaseUntil))
                .param("status", status.name())
                .param("now", utc(now))
                .param("limit", limit)
                .query(UUID.class)
                .list();
        return claimed.isEmpty() ? List.of()
                : repository.findAllById(claimed).stream().map(TransferEntity::toDomain).toList();
    }

    @Override
    public Map<TransferStatus, Long> countByStatusUnchangedSince(Collection<TransferStatus> statuses,
                                                                Instant threshold) {
        Map<TransferStatus, Long> counts = new EnumMap<>(TransferStatus.class);
        jdbc.sql("""
                        SELECT status, count(*) AS stuck FROM transfer
                        WHERE status IN (:statuses) AND status_changed_at < :threshold
                        GROUP BY status
                        """)
                .param("statuses", statuses.stream().map(TransferStatus::name).toList())
                .param("threshold", utc(threshold))
                .query((resultSet, rowNumber) -> Map.entry(TransferStatus.valueOf(resultSet.getString("status")),
                        resultSet.getLong("stuck")))
                .list()
                .forEach(row -> counts.put(row.getKey(), row.getValue()));
        return counts;
    }

    @Override
    public List<UUID> findOldestUnchangedSince(TransferStatus status, Instant threshold, int limit) {
        return jdbc.sql("""
                        SELECT id FROM transfer
                        WHERE status = :status AND status_changed_at < :threshold
                        ORDER BY status_changed_at
                        LIMIT :limit
                        """)
                .param("status", status.name())
                .param("threshold", utc(threshold))
                .param("limit", limit)
                .query(UUID.class)
                .list();
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}

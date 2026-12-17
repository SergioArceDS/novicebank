package com.novicebank.account.infrastructure.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface AccountJpaRepository extends JpaRepository<AccountEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AccountEntity a where a.id = :id and a.ownerId = :ownerId")
    Optional<AccountEntity> findByIdAndOwnerIdForUpdate(UUID id, String ownerId);

    Optional<AccountEntity> findByIdAndOwnerId(UUID id, String ownerId);

    Optional<AccountEntity> findByNumber(String number);

    @Query("select a.id from AccountEntity a where a.number = :number")
    Optional<UUID> findIdByNumber(String number);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AccountEntity a where a.id in :ids and a.kind = :kind order by a.id")
    List<AccountEntity> findAllByIdInAndKindOrderByIdForUpdate(Collection<UUID> ids, AccountKind kind);

    List<AccountEntity> findByOwnerIdOrderByOpenedAtAscIdAsc(String ownerId);

    long countByOwnerId(String ownerId);

    boolean existsByNumber(String number);

    @Query("select a.id from AccountEntity a where a.systemCode = :systemCode")
    Optional<UUID> findIdBySystemCode(String systemCode);
}

package com.novicebank.account.infrastructure.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

interface FundHoldJpaRepository extends JpaRepository<FundHoldEntity, UUID> {

    Optional<FundHoldEntity> findByTransferId(UUID transferId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select h from FundHoldEntity h where h.transferId = :transferId")
    Optional<FundHoldEntity> findByTransferIdForUpdate(UUID transferId);

    @Query("select h.accountId from FundHoldEntity h where h.transferId = :transferId")
    Optional<UUID> findAccountIdByTransferId(UUID transferId);
}

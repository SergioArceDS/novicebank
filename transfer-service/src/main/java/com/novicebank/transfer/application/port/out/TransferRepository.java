package com.novicebank.transfer.application.port.out;

import com.novicebank.transfer.domain.transfer.Transfer;
import com.novicebank.transfer.domain.transfer.TransferId;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TransferRepository {

    void add(Transfer transfer);

    Optional<Transfer> findForUpdate(TransferId id);

    void update(Transfer transfer);

    long countPendingCreatedBefore(Instant threshold);

    List<UUID> findOldestPendingCreatedBefore(Instant threshold, int limit);
}

package com.novicebank.transfer.application.port.out;

import com.novicebank.transfer.domain.transfer.Transfer;
import com.novicebank.transfer.domain.transfer.TransferId;
import com.novicebank.transfer.domain.transfer.TransferStatus;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface TransferRepository {

    void add(Transfer transfer);

    Optional<Transfer> findForUpdate(TransferId id);

    Optional<TransferStatus> findStatus(TransferId id);

    void update(Transfer transfer);

    List<Transfer> claimDue(TransferStatus status, Instant now, Instant leaseUntil, int limit);

    Map<TransferStatus, Long> countByStatusUnchangedSince(Collection<TransferStatus> statuses, Instant threshold);

    List<UUID> findOldestUnchangedSince(TransferStatus status, Instant threshold, int limit);
}

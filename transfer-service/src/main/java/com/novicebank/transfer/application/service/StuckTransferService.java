package com.novicebank.transfer.application.service;

import com.novicebank.transfer.application.port.in.DetectStuckTransfersQuery;
import com.novicebank.transfer.application.port.in.StuckTransfers;
import com.novicebank.transfer.application.port.out.TransferRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Service
class StuckTransferService implements DetectStuckTransfersQuery {

    static final int SAMPLE_SIZE = 10;

    private final TransferRepository transfers;
    private final Clock clock;

    StuckTransferService(TransferRepository transfers, Clock clock) {
        this.transfers = transfers;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public StuckTransfers pendingLongerThan(Duration threshold) {
        Instant createdBefore = clock.instant().minus(threshold);
        long count = transfers.countPendingCreatedBefore(createdBefore);
        return new StuckTransfers(count,
                count == 0 ? List.of() : transfers.findOldestPendingCreatedBefore(createdBefore, SAMPLE_SIZE));
    }
}

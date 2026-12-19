package com.novicebank.transfer.application.service;

import com.novicebank.transfer.application.port.in.DetectStuckTransfersQuery;
import com.novicebank.transfer.application.port.in.StuckTransfers;
import com.novicebank.transfer.application.port.out.TransferRepository;
import com.novicebank.transfer.domain.transfer.TransferStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

@Service
class StuckTransferService implements DetectStuckTransfersQuery {

    static final int SAMPLE_SIZE = 10;

    private static final List<TransferStatus> WATCHED =
            Arrays.stream(TransferStatus.values()).filter(TransferStatus::advancesOnItsOwn).toList();

    private final TransferRepository transfers;
    private final Clock clock;

    StuckTransferService(TransferRepository transfers, Clock clock) {
        this.transfers = transfers;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public StuckTransfers inProgressLongerThan(Duration threshold) {
        Instant unchangedSince = clock.instant().minus(threshold);
        Map<TransferStatus, Long> counts = transfers.countByStatusUnchangedSince(WATCHED, unchangedSince);
        return new StuckTransfers(WATCHED.stream()
                .map(status -> {
                    long count = counts.getOrDefault(status, 0L);
                    return new StuckTransfers.Group(status, count, count == 0 ? List.of()
                            : transfers.findOldestUnchangedSince(status, unchangedSince, SAMPLE_SIZE));
                })
                .toList());
    }
}

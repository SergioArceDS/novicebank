package com.novicebank.transfer.application.service;

import com.novicebank.transfer.application.port.in.LedgerOutcome;
import com.novicebank.transfer.application.port.in.RecordLedgerOutcomeUseCase;
import com.novicebank.transfer.application.port.out.Inbox;
import com.novicebank.transfer.application.port.out.TransferRepository;
import com.novicebank.transfer.domain.transfer.Transfer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Objects;
import java.util.Optional;

@Service
class RecordLedgerOutcomeService implements RecordLedgerOutcomeUseCase {

    private static final Logger log = LoggerFactory.getLogger(RecordLedgerOutcomeService.class);

    private final Inbox inbox;
    private final TransferRepository transfers;
    private final Clock clock;

    RecordLedgerOutcomeService(Inbox inbox, TransferRepository transfers, Clock clock) {
        this.inbox = inbox;
        this.transfers = transfers;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void record(LedgerOutcome outcome) {
        if (!inbox.tryRecord(outcome.messageId(), outcome.kind().name(), clock.instant())) {
            log.info("Discarded duplicate message {} for transfer {}", outcome.messageId(),
                    outcome.transferId().value());
            return;
        }
        Optional<Transfer> found = transfers.findForUpdate(outcome.transferId());
        if (found.isEmpty()) {
            log.warn("Ignored a {} outcome for unknown transfer {}", outcome.kind(), outcome.transferId().value());
            return;
        }
        Transfer transfer = found.get();
        boolean applied = switch (outcome.kind()) {
            case POSTED -> transfer.complete(outcome.occurredAt());
            case REJECTED -> transfer.reject(Objects.requireNonNull(outcome.rejectionReason()),
                    outcome.occurredAt());
        };
        if (!applied) {
            log.info("Ignored a {} outcome for transfer {}, which is already {}", outcome.kind(),
                    transfer.id().value(), transfer.status());
            return;
        }
        transfers.update(transfer);
        AfterCommit.run(() -> log.info("Transfer {} is now {}{}", transfer.id().value(), transfer.status(),
                transfer.rejectionReason() == null ? "" : " (" + transfer.rejectionReason() + ")"));
    }
}

package com.novicebank.transfer.application.service;

import com.novicebank.transfer.application.port.in.LedgerOutcome;
import com.novicebank.transfer.application.port.in.RecordLedgerOutcomeUseCase;
import com.novicebank.transfer.application.port.out.Inbox;
import com.novicebank.transfer.application.port.out.PaymentInstructionRepository;
import com.novicebank.transfer.application.port.out.TransferEvents;
import com.novicebank.transfer.application.port.out.TransferRepository;
import com.novicebank.transfer.domain.transfer.Transfer;
import com.novicebank.transfer.domain.transfer.TransferType;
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
    private final PaymentInstructionRepository paymentInstructions;
    private final TransferEvents events;
    private final Clock clock;

    RecordLedgerOutcomeService(Inbox inbox, TransferRepository transfers,
                               PaymentInstructionRepository paymentInstructions, TransferEvents events,
                               Clock clock) {
        this.inbox = inbox;
        this.transfers = transfers;
        this.paymentInstructions = paymentInstructions;
        this.events = events;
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
        if (!apply(outcome, transfer)) {
            log.info("Ignored a {} outcome for {} transfer {}, which is {}", outcome.kind(), transfer.type(),
                    transfer.id().value(), transfer.status());
            return;
        }
        transfers.update(transfer);
        if (outcome.kind() == LedgerOutcome.Kind.REJECTED && transfer.type() == TransferType.INTERBANK) {
            paymentInstructions.deleteByTransferId(transfer.id());
        }
        announce(transfer, outcome);
        AfterCommit.run(() -> log.info("Transfer {} is now {}{}", transfer.id().value(), transfer.status(),
                transfer.rejectionReason() == null ? "" : " (" + transfer.rejectionReason() + ")"));
    }

    private void announce(Transfer transfer, LedgerOutcome outcome) {
        switch (transfer.status()) {
            case COMPLETED -> events.completed(transfer, outcome.creditedAccount());
            case REJECTED -> events.rejected(transfer);
            default -> {
            }
        }
    }

    private boolean apply(LedgerOutcome outcome, Transfer transfer) {
        return switch (outcome.kind()) {
            case POSTED -> transfer.markPosted(outcome.occurredAt());
            case REJECTED -> transfer.reject(Objects.requireNonNull(outcome.rejectionReason()),
                    outcome.occurredAt());
            case FUNDS_RESERVED -> transfer.markFundsReserved(outcome.occurredAt(), clock.instant());
            case FUNDS_CAPTURED -> transfer.markFundsCaptured(outcome.occurredAt());
            case FUNDS_RELEASED -> transfer.markFundsReleased(outcome.occurredAt());
        };
    }
}

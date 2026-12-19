package com.novicebank.transfer.application.service;

import com.novicebank.transfer.application.port.in.IdempotentResult;
import com.novicebank.transfer.application.port.in.ResolutionView;
import com.novicebank.transfer.application.port.in.ResolveManualReviewCommand;
import com.novicebank.transfer.application.port.in.ResolveManualReviewUseCase;
import com.novicebank.transfer.application.port.out.ClearingNetwork;
import com.novicebank.transfer.application.port.out.NetworkAnswer;
import com.novicebank.transfer.application.port.out.ResolutionAudit;
import com.novicebank.transfer.application.port.out.ResolutionAuditEvent;
import com.novicebank.transfer.application.port.out.ResolutionOutcome;
import com.novicebank.transfer.application.port.out.TransferRepository;
import com.novicebank.transfer.domain.transfer.OperatorResolution;
import com.novicebank.transfer.domain.transfer.ResolutionConflictsWithNetworkException;
import com.novicebank.transfer.domain.transfer.ResolutionDecision;
import com.novicebank.transfer.domain.transfer.Transfer;
import com.novicebank.transfer.domain.transfer.TransferNotFoundException;
import com.novicebank.transfer.domain.transfer.TransferNotInManualReviewException;
import com.novicebank.transfer.domain.transfer.TransferStatus;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.util.Objects;
import java.util.Optional;

@Service
class ResolveManualReviewService implements ResolveManualReviewUseCase {

    private static final Logger log = LoggerFactory.getLogger(ResolveManualReviewService.class);

    private final IdempotencyGuard idempotency;
    private final TransferRepository transfers;
    private final ClearingNetwork network;
    private final InterbankPayments payments;
    private final ResolutionAudit audit;
    private final TransactionOperations transactions;
    private final Clock clock;

    ResolveManualReviewService(IdempotencyGuard idempotency, TransferRepository transfers, ClearingNetwork network,
                               InterbankPayments payments, ResolutionAudit audit,
                               TransactionOperations transactions, Clock clock) {
        this.idempotency = idempotency;
        this.transfers = transfers;
        this.network = network;
        this.payments = payments;
        this.audit = audit;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Override
    public IdempotentResult<ResolutionView> resolve(ResolveManualReviewCommand command) {
        Optional<IdempotentResult<ResolutionView>> previous = idempotency.previousResult(
                IdempotentOperation.RESOLVE_MANUAL_REVIEW, command, ResolutionView.class);
        if (previous.isPresent()) {
            return previous.get();
        }

        Optional<TransferStatus> status = transfers.findStatus(command.transferId());
        if (status.isEmpty()) {
            recordRejection(command, null, ResolutionOutcome.TRANSFER_NOT_FOUND);
            throw new TransferNotFoundException();
        }
        if (status.get() != TransferStatus.MANUAL_REVIEW) {
            recordRejection(command, null, ResolutionOutcome.NOT_IN_MANUAL_REVIEW);
            throw new TransferNotInManualReviewException();
        }

        NetworkAnswer answer = network.query(command.transferId());
        if (contradicts(command.decision(), answer)) {
            recordRejection(command, answer.label(), ResolutionOutcome.CONFLICTS_WITH_NETWORK);
            throw new ResolutionConflictsWithNetworkException(answer.label());
        }

        try {
            return Objects.requireNonNull(transactions.execute(transaction -> idempotency.execute(
                    IdempotentOperation.RESOLVE_MANUAL_REVIEW, command, ResolutionView.class,
                    () -> apply(command, answer))));
        } catch (TransferNotInManualReviewException e) {
            recordRejection(command, answer.label(), ResolutionOutcome.NOT_IN_MANUAL_REVIEW);
            throw e;
        }
    }

    private ResolutionView apply(ResolveManualReviewCommand command, NetworkAnswer answer) {
        Transfer transfer = transfers.findForUpdate(command.transferId()).orElseThrow(TransferNotFoundException::new);
        OperatorResolution resolution = new OperatorResolution(command.operator(), command.decision(),
                command.note(), clock.instant());
        if (!payments.resolveByOperator(transfer, resolution)) {
            throw new TransferNotInManualReviewException();
        }
        transfers.update(transfer);
        ResolutionAuditEvent event = eventOf(command, answer.label(), ResolutionOutcome.APPLIED);
        audit.record(event);
        AfterCommit.run(() -> report(event));
        return ResolutionView.from(transfer);
    }

    private void recordRejection(ResolveManualReviewCommand command, @Nullable String networkAnswer,
                                 ResolutionOutcome outcome) {
        ResolutionAuditEvent event = eventOf(command, networkAnswer, outcome);
        transactions.executeWithoutResult(transaction -> audit.record(event));
        report(event);
    }

    private ResolutionAuditEvent eventOf(ResolveManualReviewCommand command, @Nullable String networkAnswer,
                                         ResolutionOutcome outcome) {
        return new ResolutionAuditEvent(command.transferId(), command.operator(), command.decision(), networkAnswer,
                outcome, clock.instant());
    }

    private static boolean contradicts(ResolutionDecision decision, NetworkAnswer answer) {
        return switch (decision) {
            case CONFIRM -> answer instanceof NetworkAnswer.Rejected;
            case DISCARD -> answer instanceof NetworkAnswer.Accepted;
        };
    }

    private static void report(ResolutionAuditEvent event) {
        String network = event.networkAnswer() == null ? "the network was not queried"
                : "the network answered " + event.networkAnswer();
        if (event.outcome() == ResolutionOutcome.APPLIED) {
            log.info("Operator {} resolved transfer {} with {}; {}", event.operator().value(),
                    event.transferId().value(), event.decision(), network);
        } else {
            log.warn("Operator {} could not resolve transfer {} with {}: {}; {}", event.operator().value(),
                    event.transferId().value(), event.decision(), event.outcome(), network);
        }
    }
}

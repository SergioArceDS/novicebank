package com.novicebank.transfer.application.service;

import com.novicebank.transfer.application.port.in.ReconcileTransfersUseCase;
import com.novicebank.transfer.application.port.in.ReconciliationRound;
import com.novicebank.transfer.application.port.out.ClearingNetwork;
import com.novicebank.transfer.application.port.out.NetworkAnswer;
import com.novicebank.transfer.application.port.out.PaymentOrder;
import com.novicebank.transfer.application.port.out.SagaTracing;
import com.novicebank.transfer.application.port.out.TransferRepository;
import com.novicebank.transfer.domain.transfer.NetworkRetryPolicy;
import com.novicebank.transfer.domain.transfer.Transfer;
import com.novicebank.transfer.domain.transfer.TransferId;
import com.novicebank.transfer.domain.transfer.TransferStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;

@Service
class ReconciliationService implements ReconcileTransfersUseCase {

    static final String RESENT_PREFIX = "RESENT_";
    static final String RECONCILIATION_SPAN = "interbank payment reconciliation";

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);

    private final InterbankPayments payments;
    private final ClearingNetwork network;
    private final TransferRepository transfers;
    private final NetworkRetryPolicy policy;
    private final SagaTracing tracing;
    private final TransactionOperations transactions;
    private final Clock clock;

    ReconciliationService(InterbankPayments payments, ClearingNetwork network, TransferRepository transfers,
                          NetworkRetryPolicy policy, SagaTracing tracing, TransactionOperations transactions,
                          Clock clock) {
        this.payments = payments;
        this.network = network;
        this.transfers = transfers;
        this.policy = policy;
        this.tracing = tracing;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Override
    public ReconciliationRound reconcileDue(int batchSize, Duration claimLease) {
        List<PaymentOrder> orders = payments.claim(TransferStatus.CONFIRMATION_UNKNOWN, batchSize, claimLease);
        List<UUID> escalated = new CopyOnWriteArrayList<>();
        ConcurrentBatch.forEach(orders, order -> "the reconciliation of transfer " + order.reference().value(),
                order -> {
                    if (tracing.continueTrace(order.traceparent(), RECONCILIATION_SPAN, () -> reconcile(order))) {
                        escalated.add(order.reference().value());
                    }
                });
        return new ReconciliationRound(orders.size(), escalated);
    }

    private boolean reconcile(PaymentOrder order) {
        NetworkAnswer queried = network.query(order.reference());
        boolean resent = queried instanceof NetworkAnswer.NotFound;
        NetworkAnswer answer = resent ? network.submit(order) : queried;
        if (resent) {
            log.info("The network does not know the payment of transfer {}; resent it with the same reference",
                    order.reference().value());
        }
        String label = resent ? RESENT_PREFIX + answer.label() : answer.label();
        return Boolean.TRUE.equals(transactions.execute(transaction -> record(order.reference(), answer, label)));
    }

    private boolean record(TransferId id, NetworkAnswer answer, String label) {
        Optional<Transfer> found = transfers.findForUpdate(id);
        if (found.isEmpty()) {
            log.warn("Ignored a network answer for unknown transfer {}", id.value());
            return false;
        }
        Transfer transfer = found.get();
        Instant now = clock.instant();
        if (!transfer.recordNetworkQuery(label, now)) {
            log.info("Ignored the network answer {} for transfer {}, which is {}", label, id.value(),
                    transfer.status());
            return false;
        }
        boolean escalated = false;
        if (answer instanceof NetworkAnswer.Accepted) {
            payments.acceptByNetwork(transfer, now);
        } else if (answer instanceof NetworkAnswer.Rejected rejected) {
            payments.rejectByNetwork(transfer, rejected.rejectionReason(), now);
        } else if (transfer.reconciliationExpired(now)) {
            escalated = transfer.escalateToManualReview(now);
        } else {
            transfer.scheduleNextQuery(policy, now, ThreadLocalRandom.current().nextDouble());
        }
        transfers.update(transfer);
        AfterCommit.run(() -> report(transfer, label));
        return escalated;
    }

    private static void report(Transfer transfer, String label) {
        if (transfer.status() == TransferStatus.CONFIRMATION_UNKNOWN) {
            log.info("Transfer {} is still {} after query {} answered {}; next query at {}", transfer.id().value(),
                    transfer.status(), transfer.network().queries(), label, transfer.network().nextAttemptAt());
        } else {
            log.info("Transfer {} is now {} after query {} answered {}", transfer.id().value(), transfer.status(),
                    transfer.network().queries(), label);
        }
    }
}

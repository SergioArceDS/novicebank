package com.novicebank.transfer.application.service;

import com.novicebank.transfer.application.port.in.DispatchPaymentsUseCase;
import com.novicebank.transfer.application.port.in.NetworkConcurrency;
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

@Service
class PaymentDispatchService implements DispatchPaymentsUseCase {

    static final String DISPATCH_SPAN = "interbank payment dispatch";

    private static final Logger log = LoggerFactory.getLogger(PaymentDispatchService.class);

    private final InterbankPayments payments;
    private final ClearingNetwork network;
    private final TransferRepository transfers;
    private final NetworkRetryPolicy policy;
    private final SagaTracing tracing;
    private final TransactionOperations transactions;
    private final Clock clock;
    private final InFlightWork inFlight;

    PaymentDispatchService(InterbankPayments payments, ClearingNetwork network, TransferRepository transfers,
                           NetworkRetryPolicy policy, SagaTracing tracing, TransactionOperations transactions,
                           Clock clock, NetworkConcurrency concurrency) {
        this.payments = payments;
        this.network = network;
        this.transfers = transfers;
        this.policy = policy;
        this.tracing = tracing;
        this.transactions = transactions;
        this.clock = clock;
        this.inFlight = new InFlightWork("payment-dispatch", concurrency.maxDispatchesInFlight());
    }

    @Override
    public int dispatchDue(int batchSize, Duration claimLease) {
        int wanted = Math.min(batchSize, inFlight.freeSlots());
        if (wanted == 0) {
            return 0;
        }
        List<PaymentOrder> orders = payments.claim(TransferStatus.FUNDS_RESERVED, wanted, claimLease);
        orders.forEach(order -> inFlight.start(order,
                started -> "the payment of transfer " + started.reference().value(), this::dispatch));
        return orders.size();
    }

    private void dispatch(PaymentOrder order) {
        tracing.continueTrace(order.traceparent(), DISPATCH_SPAN, () -> {
            NetworkAnswer answer = network.submit(order);
            transactions.executeWithoutResult(transaction -> record(order.reference(), answer));
            return null;
        });
    }

    private void record(TransferId id, NetworkAnswer answer) {
        Optional<Transfer> found = transfers.findForUpdate(id);
        if (found.isEmpty()) {
            log.warn("Ignored a network answer for unknown transfer {}", id.value());
            return;
        }
        Transfer transfer = found.get();
        Instant now = clock.instant();
        if (!apply(transfer, answer, now)) {
            log.info("Ignored the network answer {} for transfer {}, which is {}", answer.label(), id.value(),
                    transfer.status());
            return;
        }
        transfers.update(transfer);
        AfterCommit.run(() -> report(transfer, answer));
    }

    private boolean apply(Transfer transfer, NetworkAnswer answer, Instant now) {
        return switch (answer) {
            case NetworkAnswer.Accepted accepted -> payments.acceptByNetwork(transfer, now);
            case NetworkAnswer.Rejected rejected -> payments.rejectByNetwork(transfer, rejected.rejectionReason(), now);
            case NetworkAnswer.Processing processing -> transfer.markConfirmationUnknown(now, policy);
            case NetworkAnswer.NoAnswer noAnswer -> transfer.markConfirmationUnknown(now, policy);
            case NetworkAnswer.NotFound notFound -> transfer.postponeDispatch(policy.nextDispatchAt(now));
            case NetworkAnswer.NotProcessed notProcessed -> transfer.postponeDispatch(policy.nextDispatchAt(now));
        };
    }

    private static void report(Transfer transfer, NetworkAnswer answer) {
        switch (answer) {
            case NetworkAnswer.NotProcessed notProcessed -> log.info(
                    "The network did not process the payment of transfer {} ({}); next attempt at {}",
                    transfer.id().value(), notProcessed.cause(), transfer.network().nextAttemptAt());
            case NetworkAnswer.NoAnswer noAnswer -> log.warn(
                    "Transfer {} is now {} after the network gave no answer ({}); reconciling until {}",
                    transfer.id().value(), transfer.status(), noAnswer.cause(),
                    transfer.network().reconciliationDeadline());
            case NetworkAnswer.Processing processing -> log.warn(
                    "Transfer {} is now {} after the network answered PROCESSING; reconciling until {}",
                    transfer.id().value(), transfer.status(), transfer.network().reconciliationDeadline());
            default -> log.info("Transfer {} is now {} after the network answered {}", transfer.id().value(),
                    transfer.status(), answer.label());
        }
    }
}

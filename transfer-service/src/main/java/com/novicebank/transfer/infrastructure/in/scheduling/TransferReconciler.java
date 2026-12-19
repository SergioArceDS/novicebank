package com.novicebank.transfer.infrastructure.in.scheduling;

import com.novicebank.transfer.application.port.in.ReconcileTransfersUseCase;
import com.novicebank.transfer.application.port.in.ReconciliationRound;
import com.novicebank.transfer.infrastructure.config.InterbankProperties;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
class TransferReconciler {

    static final String MANUAL_REVIEW_METRIC = "transfers.manual_review";

    private static final Logger log = LoggerFactory.getLogger(TransferReconciler.class);

    private final ReconcileTransfersUseCase reconcileTransfers;
    private final InterbankProperties properties;
    private final Counter manualReview;

    TransferReconciler(ReconcileTransfersUseCase reconcileTransfers, InterbankProperties properties,
                       MeterRegistry meterRegistry) {
        this.reconcileTransfers = reconcileTransfers;
        this.properties = properties;
        this.manualReview = Counter.builder(MANUAL_REVIEW_METRIC)
                .description("Transfers that reached the reconciliation deadline and need a person to decide")
                .register(meterRegistry);
    }

    @Scheduled(fixedDelayString = "${novicebank.interbank.reconciliation-interval}")
    void reconcile() {
        try {
            ReconciliationRound round;
            do {
                round = reconcileTransfers.reconcileDue(properties.batchSize(), properties.claimLease());
                round.escalatedToManualReview().forEach(this::alert);
            } while (round.claimed() == properties.batchSize());
        } catch (RuntimeException e) {
            log.warn("Reconciliation failed and will be retried on the next poll", e);
        }
    }

    private void alert(UUID transferId) {
        manualReview.increment();
        log.warn("ALERT: transfer {} reached its reconciliation deadline without a definitive answer from the "
                + "network and is now MANUAL_REVIEW, with its funds still on hold", transferId);
    }
}

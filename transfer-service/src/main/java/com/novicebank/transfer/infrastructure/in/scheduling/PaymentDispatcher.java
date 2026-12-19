package com.novicebank.transfer.infrastructure.in.scheduling;

import com.novicebank.transfer.application.port.in.DispatchPaymentsUseCase;
import com.novicebank.transfer.infrastructure.config.InterbankProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class PaymentDispatcher {

    private static final Logger log = LoggerFactory.getLogger(PaymentDispatcher.class);

    private final DispatchPaymentsUseCase dispatchPayments;
    private final InterbankProperties properties;

    PaymentDispatcher(DispatchPaymentsUseCase dispatchPayments, InterbankProperties properties) {
        this.dispatchPayments = dispatchPayments;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${novicebank.interbank.dispatch-interval}")
    void dispatch() {
        try {
            int claimed;
            do {
                claimed = dispatchPayments.dispatchDue(properties.batchSize(), properties.claimLease());
            } while (claimed == properties.batchSize());
        } catch (RuntimeException e) {
            log.warn("Payment dispatch failed and will be retried on the next poll", e);
        }
    }
}

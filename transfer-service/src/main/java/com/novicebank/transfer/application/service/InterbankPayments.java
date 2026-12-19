package com.novicebank.transfer.application.service;

import com.novicebank.transfer.application.port.out.FundsCaptureRequest;
import com.novicebank.transfer.application.port.out.LedgerCommands;
import com.novicebank.transfer.application.port.out.PaymentInstructionRepository;
import com.novicebank.transfer.application.port.out.PaymentOrder;
import com.novicebank.transfer.application.port.out.TransferRepository;
import com.novicebank.transfer.application.port.out.StoredPaymentInstruction;
import com.novicebank.transfer.domain.transfer.OperatorResolution;
import com.novicebank.transfer.domain.transfer.Transfer;
import com.novicebank.transfer.domain.transfer.TransferStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Component
class InterbankPayments {

    private static final Logger log = LoggerFactory.getLogger(InterbankPayments.class);

    private final TransferRepository transfers;
    private final PaymentInstructionRepository paymentInstructions;
    private final LedgerCommands ledgerCommands;
    private final TransactionOperations transactions;
    private final Clock clock;

    InterbankPayments(TransferRepository transfers, PaymentInstructionRepository paymentInstructions,
                      LedgerCommands ledgerCommands, TransactionOperations transactions, Clock clock) {
        this.transfers = transfers;
        this.paymentInstructions = paymentInstructions;
        this.ledgerCommands = ledgerCommands;
        this.transactions = transactions;
        this.clock = clock;
    }

    List<PaymentOrder> claim(TransferStatus status, int batchSize, Duration claimLease) {
        return Objects.requireNonNull(transactions.execute(transaction -> {
            Instant now = clock.instant();
            List<PaymentOrder> orders = new ArrayList<>();
            for (Transfer transfer : transfers.claimDue(status, now, now.plus(claimLease), batchSize)) {
                Optional<StoredPaymentInstruction> instruction = paymentInstructions.find(transfer.id());
                if (instruction.isPresent()) {
                    orders.add(orderFor(transfer, instruction.get()));
                } else {
                    log.error("Transfer {} is {} but has no payment instruction; it needs manual attention",
                            transfer.id().value(), transfer.status());
                }
            }
            return orders;
        }));
    }

    boolean acceptByNetwork(Transfer transfer, Instant at) {
        return settleIf(transfer.acceptByNetwork(at), transfer);
    }

    boolean rejectByNetwork(Transfer transfer, String rejectionReason, Instant at) {
        return settleIf(transfer.rejectByNetwork(rejectionReason, at), transfer);
    }

    boolean resolveByOperator(Transfer transfer, OperatorResolution resolution) {
        return settleIf(transfer.resolveByOperator(resolution), transfer);
    }

    private boolean settleIf(boolean moved, Transfer transfer) {
        if (!moved) {
            return false;
        }
        paymentInstructions.deleteByTransferId(transfer.id());
        switch (transfer.status()) {
            case CAPTURING -> ledgerCommands.captureFunds(new FundsCaptureRequest(
                    transfer.id().value(),
                    transfer.description(),
                    Objects.requireNonNull(transfer.destinationBankCode()).value(),
                    transfer.maskedDestinationAccountNumber()));
            case RELEASING -> ledgerCommands.releaseFunds(transfer.id().value());
            default -> throw new IllegalStateException("Transfer " + transfer.id().value() + " is "
                    + transfer.status() + " and has nothing to settle");
        }
        return true;
    }

    private static PaymentOrder orderFor(Transfer transfer, StoredPaymentInstruction stored) {
        return new PaymentOrder(transfer.id(), Objects.requireNonNull(transfer.destinationBankCode()),
                stored.instruction().beneficiaryAccountNumber(), transfer.amount(), transfer.currency(),
                stored.traceparent());
    }
}

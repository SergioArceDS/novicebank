package com.novicebank.transfer.application.service;

import com.novicebank.transfer.application.exception.InvalidRequestException;
import com.novicebank.transfer.application.port.in.CreateTransferCommand;
import com.novicebank.transfer.application.port.in.CreateTransferUseCase;
import com.novicebank.transfer.application.port.in.IdempotentResult;
import com.novicebank.transfer.application.port.in.TransferView;
import com.novicebank.transfer.application.port.out.EligibilityRequest;
import com.novicebank.transfer.application.port.out.EligibilityResult;
import com.novicebank.transfer.application.port.out.FundsReservationRequest;
import com.novicebank.transfer.application.port.out.InternalTransferPostingRequest;
import com.novicebank.transfer.application.port.out.LedgerCommands;
import com.novicebank.transfer.application.port.out.PaymentInstructionRepository;
import com.novicebank.transfer.application.port.out.SagaTracing;
import com.novicebank.transfer.application.port.out.StoredPaymentInstruction;
import com.novicebank.transfer.application.port.out.TransferEligibilityChecker;
import com.novicebank.transfer.application.port.out.TransferRepository;
import com.novicebank.transfer.domain.transfer.AccountNumber;
import com.novicebank.transfer.domain.transfer.PaymentInstruction;
import com.novicebank.transfer.domain.transfer.Transfer;
import com.novicebank.transfer.domain.transfer.TransferDestination;
import com.novicebank.transfer.domain.transfer.TransferId;
import com.novicebank.transfer.domain.transfer.TransferLimits;
import com.novicebank.transfer.domain.transfer.TransferNotEligibleException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.util.Currency;
import java.util.Objects;
import java.util.Optional;

@Service
class CreateTransferService implements CreateTransferUseCase {

    private static final Logger log = LoggerFactory.getLogger(CreateTransferService.class);

    private final IdempotencyGuard idempotency;
    private final TransferEligibilityChecker eligibility;
    private final TransferRepository transfers;
    private final PaymentInstructionRepository paymentInstructions;
    private final LedgerCommands ledgerCommands;
    private final TransferLimits limits;
    private final TransactionOperations transactions;
    private final SagaTracing tracing;
    private final Clock clock;

    CreateTransferService(IdempotencyGuard idempotency, TransferEligibilityChecker eligibility,
                          TransferRepository transfers, PaymentInstructionRepository paymentInstructions,
                          LedgerCommands ledgerCommands, TransferLimits limits, TransactionOperations transactions,
                          SagaTracing tracing, Clock clock) {
        this.idempotency = idempotency;
        this.eligibility = eligibility;
        this.transfers = transfers;
        this.paymentInstructions = paymentInstructions;
        this.ledgerCommands = ledgerCommands;
        this.limits = limits;
        this.transactions = transactions;
        this.tracing = tracing;
        this.clock = clock;
    }

    @Override
    public IdempotentResult<TransferView> create(CreateTransferCommand command) {
        Optional<IdempotentResult<TransferView>> previous =
                idempotency.previousResult(IdempotentOperation.CREATE_TRANSFER, command, TransferView.class);
        if (previous.isPresent()) {
            return previous.get();
        }

        Currency currency = currencyOf(command.currency());
        limits.ensureAllowed(command.amount());
        EligibilityResult result = eligibility.check(new EligibilityRequest(command.sourceAccountId(),
                internalDestinationOf(command.destination()), command.amount(), command.currency()));
        if (result.outcome() == EligibilityResult.Outcome.REJECTED) {
            throw new TransferNotEligibleException(Objects.requireNonNull(result.reason()));
        }

        return Objects.requireNonNull(transactions.execute(status -> idempotency.execute(
                IdempotentOperation.CREATE_TRANSFER, command, TransferView.class,
                () -> register(command, currency))));
    }

    private TransferView register(CreateTransferCommand command, Currency currency) {
        Transfer transfer = Transfer.request(TransferId.newId(), command.initiator(), command.sourceAccountId(),
                command.destination(), command.amount(), currency, command.description(), clock.instant());
        transfers.add(transfer);
        switch (command.destination()) {
            case TransferDestination.Internal internal -> ledgerCommands.postInternalTransfer(
                    new InternalTransferPostingRequest(
                            transfer.id().value(),
                            transfer.initiator().value(),
                            transfer.sourceAccountId(),
                            internal.accountNumber(),
                            transfer.amount().toPlainString(),
                            currency.getCurrencyCode(),
                            transfer.description()));
            case TransferDestination.Interbank interbank -> {
                paymentInstructions.add(new StoredPaymentInstruction(new PaymentInstruction(transfer.id(),
                        interbank.accountNumber(), transfer.createdAt()), tracing.currentTraceparent()));
                ledgerCommands.reserveFunds(new FundsReservationRequest(
                        transfer.id().value(),
                        transfer.initiator().value(),
                        transfer.sourceAccountId(),
                        transfer.amount().toPlainString(),
                        currency.getCurrencyCode()));
            }
        }
        AfterCommit.run(() -> log.info("Transfer {} accepted as PENDING ({})", transfer.id().value(),
                transfer.type()));
        return TransferView.from(transfer);
    }

    private static @Nullable AccountNumber internalDestinationOf(TransferDestination destination) {
        return destination instanceof TransferDestination.Internal internal ? internal.accountNumber() : null;
    }

    private static Currency currencyOf(String code) {
        try {
            return Currency.getInstance(code);
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException("currency", "must be an ISO 4217 currency code");
        }
    }
}

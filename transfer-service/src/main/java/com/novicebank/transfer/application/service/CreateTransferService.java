package com.novicebank.transfer.application.service;

import com.novicebank.transfer.application.exception.InvalidRequestException;
import com.novicebank.transfer.application.port.in.CreateTransferCommand;
import com.novicebank.transfer.application.port.in.CreateTransferUseCase;
import com.novicebank.transfer.application.port.in.IdempotentResult;
import com.novicebank.transfer.application.port.in.TransferView;
import com.novicebank.transfer.application.port.out.EligibilityRequest;
import com.novicebank.transfer.application.port.out.EligibilityResult;
import com.novicebank.transfer.application.port.out.InternalTransferPostingRequest;
import com.novicebank.transfer.application.port.out.LedgerCommands;
import com.novicebank.transfer.application.port.out.TransferEligibilityChecker;
import com.novicebank.transfer.application.port.out.TransferRepository;
import com.novicebank.transfer.domain.transfer.Transfer;
import com.novicebank.transfer.domain.transfer.TransferId;
import com.novicebank.transfer.domain.transfer.TransferLimits;
import com.novicebank.transfer.domain.transfer.TransferNotEligibleException;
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
    private final LedgerCommands ledgerCommands;
    private final TransferLimits limits;
    private final TransactionOperations transactions;
    private final Clock clock;

    CreateTransferService(IdempotencyGuard idempotency, TransferEligibilityChecker eligibility,
                          TransferRepository transfers, LedgerCommands ledgerCommands, TransferLimits limits,
                          TransactionOperations transactions, Clock clock) {
        this.idempotency = idempotency;
        this.eligibility = eligibility;
        this.transfers = transfers;
        this.ledgerCommands = ledgerCommands;
        this.limits = limits;
        this.transactions = transactions;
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
                command.destinationAccountNumber(), command.amount(), command.currency()));
        if (result.outcome() == EligibilityResult.Outcome.REJECTED) {
            throw new TransferNotEligibleException(Objects.requireNonNull(result.reason()));
        }

        return Objects.requireNonNull(transactions.execute(status -> idempotency.execute(
                IdempotentOperation.CREATE_TRANSFER, command, TransferView.class,
                () -> register(command, currency))));
    }

    private TransferView register(CreateTransferCommand command, Currency currency) {
        Transfer transfer = Transfer.requestInternal(TransferId.newId(), command.initiator(),
                command.sourceAccountId(), command.destinationAccountNumber(), command.amount(), currency,
                command.description(), clock.instant());
        transfers.add(transfer);
        ledgerCommands.postInternalTransfer(new InternalTransferPostingRequest(
                transfer.id().value(),
                transfer.initiator().value(),
                transfer.sourceAccountId(),
                command.destinationAccountNumber(),
                transfer.amount().toPlainString(),
                currency.getCurrencyCode(),
                transfer.description()));
        AfterCommit.run(() -> log.info("Transfer {} accepted as PENDING", transfer.id().value()));
        return TransferView.from(transfer);
    }

    private static Currency currencyOf(String code) {
        try {
            return Currency.getInstance(code);
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException("currency", "must be an ISO 4217 currency code");
        }
    }
}

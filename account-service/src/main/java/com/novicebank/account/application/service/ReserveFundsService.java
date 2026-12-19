package com.novicebank.account.application.service;

import com.novicebank.account.application.port.in.ReserveFundsCommand;
import com.novicebank.account.application.port.in.ReserveFundsUseCase;
import com.novicebank.account.application.port.out.AccountRepository;
import com.novicebank.account.application.port.out.FundHoldRepository;
import com.novicebank.account.application.port.out.FundsReservedEvent;
import com.novicebank.account.application.port.out.Inbox;
import com.novicebank.account.application.port.out.LedgerCommandRejectedEvent;
import com.novicebank.account.application.port.out.LedgerEvents;
import com.novicebank.account.domain.account.Account;
import com.novicebank.account.domain.hold.FundHold;
import com.novicebank.account.domain.transfer.InterbankTransferPolicy;
import com.novicebank.account.domain.transfer.TransferRejectionReason;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

@Service
class ReserveFundsService implements ReserveFundsUseCase {

    static final String COMMAND_TYPE = "ReserveFunds";

    private static final Logger log = LoggerFactory.getLogger(ReserveFundsService.class);

    private final Inbox inbox;
    private final AccountRepository accounts;
    private final FundHoldRepository holds;
    private final LedgerEvents events;
    private final InterbankTransferPolicy policy;
    private final Clock clock;

    ReserveFundsService(Inbox inbox, AccountRepository accounts, FundHoldRepository holds, LedgerEvents events,
                        InterbankTransferPolicy policy, Clock clock) {
        this.inbox = inbox;
        this.accounts = accounts;
        this.holds = holds;
        this.events = events;
        this.policy = policy;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void reserve(ReserveFundsCommand command) {
        if (!inbox.tryRecord(command.messageId(), COMMAND_TYPE, clock.instant())) {
            log.info("Discarded duplicate message {} for transfer {}", command.messageId(), command.transferId());
            return;
        }

        Account source = ownedSource(command);
        Optional<FundHold> existing = holds.findByTransferId(command.transferId());
        if (existing.isPresent()) {
            log.info("Transfer {} already has hold {}; publishing FundsReserved again", command.transferId(),
                    existing.get().id().value());
            events.fundsReserved(toEvent(existing.get()));
            return;
        }

        Optional<TransferRejectionReason> rejection = policy.evaluate(source, command.amount(), command.currency());
        if (rejection.isPresent()) {
            reject(command, rejection.get());
        } else {
            placeHold(command, Objects.requireNonNull(source));
        }
    }

    private @Nullable Account ownedSource(ReserveFundsCommand command) {
        return accounts.lockInIdOrder(Set.of(command.sourceAccountId())).stream()
                .filter(account -> account.owner().equals(command.initiator()))
                .findFirst()
                .orElse(null);
    }

    private void placeHold(ReserveFundsCommand command, Account source) {
        FundHold hold = policy.reserve(source, command.transferId(), command.amount(), command.currency(),
                clock.instant());
        accounts.update(source);
        holds.add(hold);
        events.fundsReserved(toEvent(hold));
        AfterCommit.run(() -> log.info("Reserved funds for transfer {} with hold {}", command.transferId(),
                hold.id().value()));
    }

    private void reject(ReserveFundsCommand command, TransferRejectionReason reason) {
        events.ledgerCommandRejected(new LedgerCommandRejectedEvent(command.transferId(), COMMAND_TYPE, reason.name()));
        AfterCommit.run(() -> log.info("Reservation for transfer {} rejected: {}", command.transferId(), reason));
    }

    private static FundsReservedEvent toEvent(FundHold hold) {
        return new FundsReservedEvent(
                hold.transferId(),
                hold.id().value(),
                hold.accountId().value(),
                hold.amount().toPlainString(),
                hold.amount().currency().getCurrencyCode(),
                hold.reservedAt());
    }
}

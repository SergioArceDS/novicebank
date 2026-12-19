package com.novicebank.account.application.service;

import com.novicebank.account.application.exception.InconsistentLedgerCommandException;
import com.novicebank.account.application.port.in.CaptureFundsCommand;
import com.novicebank.account.application.port.in.CaptureFundsUseCase;
import com.novicebank.account.application.port.out.AccountRepository;
import com.novicebank.account.application.port.out.FundHoldRepository;
import com.novicebank.account.application.port.out.FundsCapturedEvent;
import com.novicebank.account.application.port.out.Inbox;
import com.novicebank.account.application.port.out.LedgerEvents;
import com.novicebank.account.application.port.out.LedgerRepository;
import com.novicebank.account.application.port.out.SystemAccountRepository;
import com.novicebank.account.domain.account.Account;
import com.novicebank.account.domain.hold.FundHold;
import com.novicebank.account.domain.ledger.LedgerTransaction;
import com.novicebank.account.domain.transfer.InterbankTransferPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Objects;

@Service
class CaptureFundsService implements CaptureFundsUseCase {

    static final String COMMAND_TYPE = "CaptureFunds";

    private static final Logger log = LoggerFactory.getLogger(CaptureFundsService.class);

    private final Inbox inbox;
    private final FundHoldLocker locker;
    private final AccountRepository accounts;
    private final SystemAccountRepository systemAccounts;
    private final FundHoldRepository holds;
    private final LedgerRepository ledger;
    private final LedgerEvents events;
    private final InterbankTransferPolicy policy;
    private final Clock clock;

    CaptureFundsService(Inbox inbox, FundHoldLocker locker, AccountRepository accounts,
                        SystemAccountRepository systemAccounts, FundHoldRepository holds, LedgerRepository ledger,
                        LedgerEvents events, InterbankTransferPolicy policy, Clock clock) {
        this.inbox = inbox;
        this.locker = locker;
        this.accounts = accounts;
        this.systemAccounts = systemAccounts;
        this.holds = holds;
        this.ledger = ledger;
        this.events = events;
        this.policy = policy;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void capture(CaptureFundsCommand command) {
        if (!inbox.tryRecord(command.messageId(), COMMAND_TYPE, clock.instant())) {
            log.info("Discarded duplicate message {} for transfer {}", command.messageId(), command.transferId());
            return;
        }

        LockedHold locked = locker.lock(command.transferId(), COMMAND_TYPE);
        FundHold hold = locked.hold();
        switch (hold.status()) {
            case ACTIVE -> captureActive(command, hold, locked.account());
            case CAPTURED -> {
                log.info("Hold of transfer {} is already captured; publishing FundsCaptured again",
                        command.transferId());
                events.fundsCaptured(toEvent(hold));
            }
            case RELEASED -> throw new InconsistentLedgerCommandException(COMMAND_TYPE, command.transferId(),
                    "the hold was already released");
        }
    }

    private void captureActive(CaptureFundsCommand command, FundHold hold, Account source) {
        LedgerTransaction transaction = policy.capture(hold, source,
                systemAccounts.clearingAccountFor(source.currency()), command.description(), command.counterparty(),
                clock.instant());
        accounts.update(source);
        ledger.add(transaction);
        holds.update(hold);
        events.fundsCaptured(toEvent(hold));
        AfterCommit.run(() -> log.info("Captured hold of transfer {} as ledger transaction {}", command.transferId(),
                transaction.id().value()));
    }

    private static FundsCapturedEvent toEvent(FundHold hold) {
        return new FundsCapturedEvent(
                hold.transferId(),
                Objects.requireNonNull(hold.ledgerTransactionId()).value(),
                hold.accountId().value(),
                hold.amount().toPlainString(),
                hold.amount().currency().getCurrencyCode(),
                Objects.requireNonNull(hold.resolvedAt()));
    }
}

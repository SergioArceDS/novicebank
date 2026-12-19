package com.novicebank.account.application.service;

import com.novicebank.account.application.exception.InconsistentLedgerCommandException;
import com.novicebank.account.application.port.in.ReleaseFundsCommand;
import com.novicebank.account.application.port.in.ReleaseFundsUseCase;
import com.novicebank.account.application.port.out.AccountRepository;
import com.novicebank.account.application.port.out.FundHoldRepository;
import com.novicebank.account.application.port.out.FundsReleasedEvent;
import com.novicebank.account.application.port.out.Inbox;
import com.novicebank.account.application.port.out.LedgerEvents;
import com.novicebank.account.domain.account.Account;
import com.novicebank.account.domain.hold.FundHold;
import com.novicebank.account.domain.transfer.InterbankTransferPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Objects;

@Service
class ReleaseFundsService implements ReleaseFundsUseCase {

    static final String COMMAND_TYPE = "ReleaseFunds";

    private static final Logger log = LoggerFactory.getLogger(ReleaseFundsService.class);

    private final Inbox inbox;
    private final FundHoldLocker locker;
    private final AccountRepository accounts;
    private final FundHoldRepository holds;
    private final LedgerEvents events;
    private final InterbankTransferPolicy policy;
    private final Clock clock;

    ReleaseFundsService(Inbox inbox, FundHoldLocker locker, AccountRepository accounts, FundHoldRepository holds,
                        LedgerEvents events, InterbankTransferPolicy policy, Clock clock) {
        this.inbox = inbox;
        this.locker = locker;
        this.accounts = accounts;
        this.holds = holds;
        this.events = events;
        this.policy = policy;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void release(ReleaseFundsCommand command) {
        if (!inbox.tryRecord(command.messageId(), COMMAND_TYPE, clock.instant())) {
            log.info("Discarded duplicate message {} for transfer {}", command.messageId(), command.transferId());
            return;
        }

        LockedHold locked = locker.lock(command.transferId(), COMMAND_TYPE);
        FundHold hold = locked.hold();
        switch (hold.status()) {
            case ACTIVE -> releaseActive(command, hold, locked.account());
            case RELEASED -> {
                log.info("Hold of transfer {} is already released; publishing FundsReleased again",
                        command.transferId());
                events.fundsReleased(toEvent(hold));
            }
            case CAPTURED -> throw new InconsistentLedgerCommandException(COMMAND_TYPE, command.transferId(),
                    "the hold was already captured");
        }
    }

    private void releaseActive(ReleaseFundsCommand command, FundHold hold, Account source) {
        policy.release(hold, source, clock.instant());
        accounts.update(source);
        holds.update(hold);
        events.fundsReleased(toEvent(hold));
        AfterCommit.run(() -> log.info("Released hold of transfer {}", command.transferId()));
    }

    private static FundsReleasedEvent toEvent(FundHold hold) {
        return new FundsReleasedEvent(hold.transferId(), Objects.requireNonNull(hold.resolvedAt()));
    }
}

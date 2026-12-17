package com.novicebank.account.application.service;

import com.novicebank.account.application.port.in.PostInternalTransferCommand;
import com.novicebank.account.application.port.in.PostInternalTransferUseCase;
import com.novicebank.account.application.port.out.AccountRepository;
import com.novicebank.account.application.port.out.Inbox;
import com.novicebank.account.application.port.out.InternalTransferPostedEvent;
import com.novicebank.account.application.port.out.LedgerCommandRejectedEvent;
import com.novicebank.account.application.port.out.LedgerEvents;
import com.novicebank.account.application.port.out.LedgerRepository;
import com.novicebank.account.domain.account.Account;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.ledger.LedgerTransaction;
import com.novicebank.account.domain.transfer.InternalTransferPolicy;
import com.novicebank.account.domain.transfer.TransferRejectionReason;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
class PostInternalTransferService implements PostInternalTransferUseCase {

    static final String COMMAND_TYPE = "PostInternalTransfer";

    private static final Logger log = LoggerFactory.getLogger(PostInternalTransferService.class);

    private final Inbox inbox;
    private final AccountRepository accounts;
    private final LedgerRepository ledger;
    private final LedgerEvents events;
    private final InternalTransferPolicy policy;
    private final Clock clock;

    PostInternalTransferService(Inbox inbox, AccountRepository accounts, LedgerRepository ledger, LedgerEvents events,
                                InternalTransferPolicy policy, Clock clock) {
        this.inbox = inbox;
        this.accounts = accounts;
        this.ledger = ledger;
        this.events = events;
        this.policy = policy;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void post(PostInternalTransferCommand command) {
        if (!inbox.tryRecord(command.messageId(), COMMAND_TYPE, clock.instant())) {
            log.info("Discarded duplicate message {} for transfer {}", command.messageId(), command.transferId());
            return;
        }

        Optional<AccountId> destinationId = accounts.findIdByNumber(command.destinationAccountNumber());
        Map<AccountId, Account> locked = lock(command.sourceAccountId(), destinationId);
        Account source = ownedSource(locked.get(command.sourceAccountId()), command);
        Account destination = destinationId.map(locked::get).orElse(null);

        Optional<TransferRejectionReason> rejection = policy.evaluate(source, destination, command.amount(),
                command.currency());
        if (rejection.isPresent()) {
            reject(command, rejection.get());
        } else {
            postTransfer(command, Objects.requireNonNull(source), Objects.requireNonNull(destination));
        }
    }

    private Map<AccountId, Account> lock(AccountId sourceId, Optional<AccountId> destinationId) {
        Set<AccountId> ids = new HashSet<>();
        ids.add(sourceId);
        destinationId.ifPresent(ids::add);
        return accounts.lockInIdOrder(ids).stream().collect(Collectors.toMap(Account::id, Function.identity()));
    }

    private void postTransfer(PostInternalTransferCommand command, Account source, Account destination) {
        LedgerTransaction transaction = policy.post(source, destination, command.amount(), command.currency(),
                command.transferId(), command.description(), clock.instant());
        accounts.update(source);
        accounts.update(destination);
        ledger.add(transaction);
        events.internalTransferPosted(new InternalTransferPostedEvent(
                command.transferId(),
                transaction.id().value(),
                source.id().value(),
                source.owner().value(),
                destination.id().value(),
                destination.owner().value(),
                transaction.entries().getFirst().amount().toPlainString(),
                source.currency().getCurrencyCode(),
                transaction.postedAt()));
        AfterCommit.run(() -> log.info("Internal transfer {} posted as ledger transaction {}",
                command.transferId(), transaction.id().value()));
    }

    private void reject(PostInternalTransferCommand command, TransferRejectionReason reason) {
        events.ledgerCommandRejected(new LedgerCommandRejectedEvent(command.transferId(), COMMAND_TYPE, reason.name()));
        AfterCommit.run(() -> log.info("Internal transfer {} rejected: {}", command.transferId(), reason));
    }

    private static @Nullable Account ownedSource(@Nullable Account account, PostInternalTransferCommand command) {
        return account != null && account.owner().equals(command.initiator()) ? account : null;
    }
}

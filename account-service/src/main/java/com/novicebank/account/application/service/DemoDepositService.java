package com.novicebank.account.application.service;

import com.novicebank.account.application.exception.InvalidRequestException;
import com.novicebank.account.application.port.in.DemoDepositView;
import com.novicebank.account.application.port.in.IdempotentResult;
import com.novicebank.account.application.port.in.MakeDemoDepositCommand;
import com.novicebank.account.application.port.in.MakeDemoDepositUseCase;
import com.novicebank.account.application.port.out.AccountRepository;
import com.novicebank.account.application.port.out.LedgerRepository;
import com.novicebank.account.application.port.out.SystemAccountRepository;
import com.novicebank.account.domain.account.Account;
import com.novicebank.account.domain.account.AccountNotFoundException;
import com.novicebank.account.domain.ledger.DemoDepositPolicy;
import com.novicebank.account.domain.ledger.EntryType;
import com.novicebank.account.domain.ledger.LedgerEntry;
import com.novicebank.account.domain.ledger.LedgerTransaction;
import com.novicebank.account.domain.money.Money;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
class DemoDepositService implements MakeDemoDepositUseCase {

    private static final Logger log = LoggerFactory.getLogger(DemoDepositService.class);

    private final AccountRepository accounts;
    private final SystemAccountRepository systemAccounts;
    private final LedgerRepository ledger;
    private final DemoDepositPolicy policy;
    private final IdempotencyGuard idempotency;
    private final Clock clock;

    DemoDepositService(AccountRepository accounts, SystemAccountRepository systemAccounts, LedgerRepository ledger,
                       DemoDepositPolicy policy, IdempotencyGuard idempotency, Clock clock) {
        this.accounts = accounts;
        this.systemAccounts = systemAccounts;
        this.ledger = ledger;
        this.policy = policy;
        this.idempotency = idempotency;
        this.clock = clock;
    }

    @Override
    @Transactional
    public IdempotentResult<DemoDepositView> deposit(MakeDemoDepositCommand command) {
        return idempotency.execute(IdempotentOperation.DEMO_DEPOSIT, command, DemoDepositView.class, () -> {
            if (policy.exceedsMaxAmount(command.amount())) {
                throw new InvalidRequestException("amount",
                        "must be less than or equal to " + policy.maxAmount().toPlainString());
            }
            Account account = accounts.findByIdAndOwnerForUpdate(command.accountId(), command.owner())
                    .orElseThrow(AccountNotFoundException::new);
            account.ensureCanReceive(command.currency());

            Instant now = clock.instant();
            Money amount = new Money(command.amount(), account.currency());
            long depositsToday = ledger.countEntriesSince(account.id(), EntryType.DEMO_DEPOSIT,
                    now.truncatedTo(ChronoUnit.DAYS));
            LedgerTransaction transaction = policy.deposit(account,
                    systemAccounts.fundingAccountFor(account.currency()), amount, depositsToday, now);

            accounts.update(account);
            ledger.add(transaction);
            AfterCommit.run(() -> log.info("Demo deposit {} posted to account {}", transaction.id().value(),
                    account.id().value()));
            return toView(transaction, account);
        });
    }

    private static DemoDepositView toView(LedgerTransaction transaction, Account account) {
        LedgerEntry credit = transaction.entries().stream()
                .filter(entry -> entry.accountId().equals(account.id()))
                .findFirst()
                .orElseThrow();
        return new DemoDepositView(
                transaction.id().value(),
                account.id().value(),
                credit.amount().toPlainString(),
                account.currency().getCurrencyCode(),
                account.balance().toPlainString(),
                transaction.postedAt());
    }
}

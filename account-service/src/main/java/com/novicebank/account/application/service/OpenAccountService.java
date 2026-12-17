package com.novicebank.account.application.service;

import com.novicebank.account.application.exception.AccountNumberUnavailableException;
import com.novicebank.account.application.port.in.AccountView;
import com.novicebank.account.application.port.in.IdempotentResult;
import com.novicebank.account.application.port.in.OpenAccountCommand;
import com.novicebank.account.application.port.in.OpenAccountUseCase;
import com.novicebank.account.application.port.out.AccountRepository;
import com.novicebank.account.domain.account.Account;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.AccountNumber;
import com.novicebank.account.domain.account.AccountOpeningPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Currency;
import java.util.random.RandomGenerator;

@Service
class OpenAccountService implements OpenAccountUseCase {

    static final int ACCOUNT_NUMBER_ATTEMPTS = 5;

    private static final Logger log = LoggerFactory.getLogger(OpenAccountService.class);

    private final AccountRepository accounts;
    private final AccountOpeningPolicy policy;
    private final IdempotencyGuard idempotency;
    private final RandomGenerator random;
    private final Clock clock;

    OpenAccountService(AccountRepository accounts, AccountOpeningPolicy policy, IdempotencyGuard idempotency,
                       RandomGenerator random, Clock clock) {
        this.accounts = accounts;
        this.policy = policy;
        this.idempotency = idempotency;
        this.random = random;
        this.clock = clock;
    }

    @Override
    @Transactional
    public IdempotentResult<AccountView> open(OpenAccountCommand command) {
        return idempotency.execute(IdempotentOperation.OPEN_ACCOUNT, command, AccountView.class, () -> {
            Currency currency = policy.supportedCurrency(command.currency());
            accounts.lockOwner(command.owner());
            policy.ensureCanOpenAnother(accounts.countByOwner(command.owner()));
            Account account = Account.open(AccountId.newId(), uniqueAccountNumber(), command.owner(), currency,
                    clock.instant());
            accounts.add(account);
            AfterCommit.run(() -> log.info("Account {} opened", account.id().value()));
            return AccountView.from(account);
        });
    }

    private AccountNumber uniqueAccountNumber() {
        for (int attempt = 0; attempt < ACCOUNT_NUMBER_ATTEMPTS; attempt++) {
            AccountNumber candidate = AccountNumber.random(random);
            if (!accounts.existsByNumber(candidate)) {
                return candidate;
            }
        }
        throw new AccountNumberUnavailableException(ACCOUNT_NUMBER_ATTEMPTS);
    }
}

package com.novicebank.account.application.service;

import com.novicebank.account.application.exception.InconsistentLedgerCommandException;
import com.novicebank.account.application.port.out.AccountRepository;
import com.novicebank.account.application.port.out.FundHoldRepository;
import com.novicebank.account.domain.account.Account;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.hold.FundHold;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.UUID;

@Component
class FundHoldLocker {

    private final FundHoldRepository holds;
    private final AccountRepository accounts;

    FundHoldLocker(FundHoldRepository holds, AccountRepository accounts) {
        this.holds = holds;
        this.accounts = accounts;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    LockedHold lock(UUID transferId, String commandType) {
        AccountId accountId = holds.findAccountIdByTransferId(transferId)
                .orElseThrow(() -> new InconsistentLedgerCommandException(commandType, transferId,
                        "there is no hold for this transfer"));
        Account account = accounts.lockInIdOrder(Set.of(accountId)).stream()
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Account " + accountId.value() + " of a hold is missing"));
        FundHold hold = holds.findByTransferIdForUpdate(transferId).orElseThrow();
        return new LockedHold(hold, account);
    }
}

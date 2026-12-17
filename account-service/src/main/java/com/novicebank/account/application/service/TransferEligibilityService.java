package com.novicebank.account.application.service;

import com.novicebank.account.application.port.in.CheckTransferEligibilityQuery;
import com.novicebank.account.application.port.in.TransferEligibility;
import com.novicebank.account.application.port.in.TransferEligibilityRequest;
import com.novicebank.account.application.port.out.AccountRepository;
import com.novicebank.account.domain.account.Account;
import com.novicebank.account.domain.transfer.InternalTransferPolicy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
class TransferEligibilityService implements CheckTransferEligibilityQuery {

    private final AccountRepository accounts;
    private final InternalTransferPolicy policy;

    TransferEligibilityService(AccountRepository accounts, InternalTransferPolicy policy) {
        this.accounts = accounts;
        this.policy = policy;
    }

    @Override
    public TransferEligibility check(TransferEligibilityRequest request) {
        Account source = accounts.findByIdAndOwner(request.sourceAccountId(), request.owner()).orElse(null);
        Account destination = accounts.findByNumber(request.destinationAccountNumber()).orElse(null);
        return policy.evaluate(source, destination, request.amount(), request.currency())
                .map(TransferEligibility::rejected)
                .orElseGet(TransferEligibility::granted);
    }
}

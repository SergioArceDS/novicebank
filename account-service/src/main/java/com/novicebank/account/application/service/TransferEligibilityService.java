package com.novicebank.account.application.service;

import com.novicebank.account.application.port.in.CheckTransferEligibilityQuery;
import com.novicebank.account.application.port.in.TransferEligibility;
import com.novicebank.account.application.port.in.TransferEligibilityRequest;
import com.novicebank.account.application.port.out.AccountRepository;
import com.novicebank.account.domain.account.Account;
import com.novicebank.account.domain.account.AccountNumber;
import com.novicebank.account.domain.transfer.InterbankTransferPolicy;
import com.novicebank.account.domain.transfer.InternalTransferPolicy;
import com.novicebank.account.domain.transfer.TransferRejectionReason;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@Transactional(readOnly = true)
class TransferEligibilityService implements CheckTransferEligibilityQuery {

    private final AccountRepository accounts;
    private final InternalTransferPolicy internalPolicy;
    private final InterbankTransferPolicy interbankPolicy;

    TransferEligibilityService(AccountRepository accounts, InternalTransferPolicy internalPolicy,
                               InterbankTransferPolicy interbankPolicy) {
        this.accounts = accounts;
        this.internalPolicy = internalPolicy;
        this.interbankPolicy = interbankPolicy;
    }

    @Override
    public TransferEligibility check(TransferEligibilityRequest request) {
        Account source = accounts.findByIdAndOwner(request.sourceAccountId(), request.owner()).orElse(null);
        AccountNumber destinationNumber = request.destinationAccountNumber();
        Optional<TransferRejectionReason> rejection = destinationNumber == null
                ? interbankPolicy.evaluate(source, request.amount(), request.currency())
                : internalPolicy.evaluate(source, accounts.findByNumber(destinationNumber).orElse(null),
                        request.amount(), request.currency());
        return rejection.map(TransferEligibility::rejected).orElseGet(TransferEligibility::granted);
    }
}

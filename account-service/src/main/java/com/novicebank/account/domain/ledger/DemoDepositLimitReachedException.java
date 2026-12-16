package com.novicebank.account.domain.ledger;

import com.novicebank.account.domain.shared.DomainException;

public class DemoDepositLimitReachedException extends DomainException {

    public DemoDepositLimitReachedException(int maxPerDay) {
        super("DEMO_DEPOSIT_LIMIT_REACHED", "An account can receive at most " + maxPerDay + " demo deposits per UTC day.");
    }
}

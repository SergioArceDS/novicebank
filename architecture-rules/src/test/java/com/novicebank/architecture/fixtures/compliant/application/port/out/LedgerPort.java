package com.novicebank.architecture.fixtures.compliant.application.port.out;

import com.novicebank.architecture.fixtures.compliant.domain.Money;

public interface LedgerPort {

    void post(Money money);
}

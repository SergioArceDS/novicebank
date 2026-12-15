package com.novicebank.architecture.fixtures.compliant.application.service;

import com.novicebank.architecture.fixtures.compliant.application.port.in.MoveMoneyUseCase;
import com.novicebank.architecture.fixtures.compliant.application.port.out.LedgerPort;
import com.novicebank.architecture.fixtures.compliant.domain.Money;

public class MoveMoneyService implements MoveMoneyUseCase {

    private final LedgerPort ledgerPort;

    public MoveMoneyService(LedgerPort ledgerPort) {
        this.ledgerPort = ledgerPort;
    }

    @Override
    public void move(Money money) {
        ledgerPort.post(money);
    }
}

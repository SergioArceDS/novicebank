package com.novicebank.architecture.fixtures.compliant.application.port.in;

import com.novicebank.architecture.fixtures.compliant.domain.Money;

public interface MoveMoneyUseCase {

    void move(Money money);
}

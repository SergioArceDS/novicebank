package com.novicebank.architecture.fixtures.compliant.infrastructure.in;

import com.novicebank.architecture.fixtures.compliant.application.port.in.MoveMoneyUseCase;
import com.novicebank.architecture.fixtures.compliant.domain.Money;

public class MoveMoneyController {

    private final MoveMoneyUseCase moveMoneyUseCase;

    public MoveMoneyController(MoveMoneyUseCase moveMoneyUseCase) {
        this.moveMoneyUseCase = moveMoneyUseCase;
    }

    public void handle(Money money) {
        moveMoneyUseCase.move(money);
    }
}

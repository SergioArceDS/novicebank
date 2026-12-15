package com.novicebank.architecture.fixtures.violations.serviceinjection.infrastructure.in;

import com.novicebank.architecture.fixtures.violations.serviceinjection.application.service.DepositService;

public class DepositController {

    private final DepositService depositService;

    public DepositController(DepositService depositService) {
        this.depositService = depositService;
    }

    public void handle() {
        depositService.deposit();
    }
}

package com.novicebank.architecture.fixtures.violations.adaptershortcut.infrastructure.in;

import com.novicebank.architecture.fixtures.violations.adaptershortcut.infrastructure.out.BalanceRepository;

public class BalanceController {

    private final BalanceRepository repository;

    public BalanceController(BalanceRepository repository) {
        this.repository = repository;
    }

    public String balance() {
        return repository.find();
    }
}

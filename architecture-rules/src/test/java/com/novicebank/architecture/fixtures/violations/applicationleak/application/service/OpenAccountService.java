package com.novicebank.architecture.fixtures.violations.applicationleak.application.service;

import com.novicebank.architecture.fixtures.violations.applicationleak.infrastructure.out.AccountJpaRepository;

public class OpenAccountService {

    private final AccountJpaRepository repository;

    public OpenAccountService(AccountJpaRepository repository) {
        this.repository = repository;
    }

    public void open() {
        repository.save();
    }
}

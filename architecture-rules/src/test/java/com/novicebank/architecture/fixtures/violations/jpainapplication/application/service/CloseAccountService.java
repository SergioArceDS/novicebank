package com.novicebank.architecture.fixtures.violations.jpainapplication.application.service;

import jakarta.persistence.EntityManager;

public class CloseAccountService {

    private final EntityManager entityManager;

    public CloseAccountService(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public void close(Object account) {
        entityManager.remove(account);
    }
}

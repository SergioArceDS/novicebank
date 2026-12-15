package com.novicebank.architecture.fixtures.compliant.infrastructure.out;

import com.novicebank.architecture.fixtures.compliant.application.port.out.LedgerPort;
import com.novicebank.architecture.fixtures.compliant.domain.Money;
import jakarta.persistence.EntityManager;

public class JpaLedgerAdapter implements LedgerPort {

    private final EntityManager entityManager;

    public JpaLedgerAdapter(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public void post(Money money) {
        entityManager.persist(money);
    }
}

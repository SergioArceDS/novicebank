package com.novicebank.account.infrastructure.out.persistence;

import com.novicebank.account.application.port.out.AccountRepository;
import com.novicebank.account.application.port.out.SystemAccountRepository;
import com.novicebank.account.domain.account.Account;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.AccountNumber;
import com.novicebank.account.domain.account.OwnerId;
import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
class JpaAccountRepository implements AccountRepository, SystemAccountRepository {

    private static final String OPENING_LOCK_NAMESPACE = "account-opening:";

    private final AccountJpaRepository repository;
    private final EntityManager entityManager;
    private final JdbcClient jdbc;

    JpaAccountRepository(AccountJpaRepository repository, EntityManager entityManager, JdbcClient jdbc) {
        this.repository = repository;
        this.entityManager = entityManager;
        this.jdbc = jdbc;
    }

    @Override
    public void lockOwner(OwnerId owner) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:lockName, 0))")
                .param("lockName", OPENING_LOCK_NAMESPACE + owner.value())
                .query()
                .listOfRows();
    }

    @Override
    public long countByOwner(OwnerId owner) {
        return repository.countByOwnerId(owner.value());
    }

    @Override
    public boolean existsByNumber(AccountNumber number) {
        return repository.existsByNumber(number.value());
    }

    @Override
    public void add(Account account) {
        entityManager.persist(AccountEntity.fromCustomerAccount(account));
    }

    @Override
    public void update(Account account) {
        AccountEntity entity = entityManager.find(AccountEntity.class, account.id().value());
        if (entity == null) {
            throw new IllegalStateException("Account " + account.id() + " does not exist");
        }
        entity.apply(account);
    }

    @Override
    public Optional<Account> findByIdAndOwnerForUpdate(AccountId id, OwnerId owner) {
        return repository.findByIdAndOwnerIdForUpdate(id.value(), owner.value()).map(AccountEntity::toDomain);
    }

    @Override
    public Optional<Account> findByIdAndOwner(AccountId id, OwnerId owner) {
        return repository.findByIdAndOwnerId(id.value(), owner.value()).map(AccountEntity::toDomain);
    }

    @Override
    public Optional<Account> findByNumber(AccountNumber number) {
        return repository.findByNumber(number.value()).map(AccountEntity::toDomain);
    }

    @Override
    public Optional<AccountId> findIdByNumber(AccountNumber number) {
        return repository.findIdByNumber(number.value()).map(AccountId::new);
    }

    @Override
    public List<Account> lockInIdOrder(Set<AccountId> ids) {
        return repository.findAllByIdInAndKindOrderByIdForUpdate(ids.stream().map(AccountId::value).toList(),
                        AccountKind.CUSTOMER).stream()
                .map(AccountEntity::toDomain)
                .toList();
    }

    @Override
    public List<Account> findByOwner(OwnerId owner) {
        return repository.findByOwnerIdOrderByOpenedAtAscIdAsc(owner.value()).stream()
                .map(AccountEntity::toDomain)
                .toList();
    }

    @Override
    public AccountId fundingAccountFor(Currency currency) {
        return systemAccount("FUNDING_" + currency.getCurrencyCode());
    }

    @Override
    public AccountId clearingAccountFor(Currency currency) {
        return systemAccount("CLEARING_" + currency.getCurrencyCode());
    }

    private AccountId systemAccount(String systemCode) {
        return repository.findIdBySystemCode(systemCode)
                .map(AccountId::new)
                .orElseThrow(() -> new IllegalStateException("Missing system account " + systemCode));
    }
}

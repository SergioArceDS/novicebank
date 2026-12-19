package com.novicebank.account.domain.transfer;

import com.novicebank.account.domain.account.Account;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.AccountNumber;
import com.novicebank.account.domain.account.AccountStatus;
import com.novicebank.account.domain.account.OwnerId;
import com.novicebank.account.domain.ledger.Counterparty;
import com.novicebank.account.domain.ledger.Direction;
import com.novicebank.account.domain.ledger.EntryType;
import com.novicebank.account.domain.ledger.LedgerEntry;
import com.novicebank.account.domain.ledger.LedgerTransaction;
import com.novicebank.account.domain.ledger.TransactionType;
import com.novicebank.account.domain.money.Money;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.Random;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.tuple;

class InternalTransferPolicyTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final Currency EUR = Currency.getInstance("EUR");
    private static final Instant NOW = Instant.parse("2026-12-14T15:30:00Z");
    private static final Random RANDOM = new Random(42);

    private final InternalTransferPolicy policy = new InternalTransferPolicy();

    @Test
    void allowsATransferCoveredByTheAvailableBalance() {
        Account source = account(USD, AccountStatus.ACTIVE, "150.00");

        assertThat(policy.evaluate(source, account(USD), new BigDecimal("150.00"), "USD")).isEmpty();
    }

    @Test
    void rejectsAMissingSourceAccount() {
        assertThat(policy.evaluate(null, account(USD), new BigDecimal("1.00"), "USD"))
                .contains(TransferRejectionReason.SOURCE_ACCOUNT_NOT_FOUND);
    }

    @ParameterizedTest
    @EnumSource(value = AccountStatus.class, names = "ACTIVE", mode = EnumSource.Mode.EXCLUDE)
    void rejectsASourceAccountThatIsNotActive(AccountStatus status) {
        Account source = account(USD, status, "100.00");

        assertThat(policy.evaluate(source, account(USD), new BigDecimal("1.00"), "USD"))
                .contains(TransferRejectionReason.ACCOUNT_NOT_ACTIVE);
    }

    @Test
    void rejectsAMissingDestinationAccount() {
        Account source = account(USD, AccountStatus.ACTIVE, "100.00");

        assertThat(policy.evaluate(source, null, new BigDecimal("1.00"), "USD"))
                .contains(TransferRejectionReason.DESTINATION_ACCOUNT_NOT_FOUND);
    }

    @ParameterizedTest
    @EnumSource(value = AccountStatus.class, names = "ACTIVE", mode = EnumSource.Mode.EXCLUDE)
    void presentsAnInactiveDestinationAsMissing(AccountStatus status) {
        Account source = account(USD, AccountStatus.ACTIVE, "100.00");

        assertThat(policy.evaluate(source, account(USD, status, "0.00"), new BigDecimal("1.00"), "USD"))
                .contains(TransferRejectionReason.DESTINATION_ACCOUNT_NOT_FOUND);
    }

    @Test
    void rejectsATransferToTheSameAccount() {
        Account source = account(USD, AccountStatus.ACTIVE, "100.00");

        assertThat(policy.evaluate(source, source, new BigDecimal("1.00"), "USD"))
                .contains(TransferRejectionReason.SAME_ACCOUNT);
    }

    @Test
    void rejectsAccountsInDifferentCurrencies() {
        Account source = account(USD, AccountStatus.ACTIVE, "100.00");

        assertThat(policy.evaluate(source, account(EUR), new BigDecimal("1.00"), "USD"))
                .contains(TransferRejectionReason.CURRENCY_MISMATCH);
    }

    @Test
    void rejectsAnOrderInAnotherCurrency() {
        Account source = account(USD, AccountStatus.ACTIVE, "100.00");

        assertThat(policy.evaluate(source, account(USD), new BigDecimal("1.00"), "EUR"))
                .contains(TransferRejectionReason.CURRENCY_MISMATCH);
    }

    @Test
    void rejectsAnAmountAboveTheAvailableBalance() {
        Account source = account(USD, AccountStatus.ACTIVE, "149.99");

        assertThat(policy.evaluate(source, account(USD), new BigDecimal("150.00"), "USD"))
                .contains(TransferRejectionReason.INSUFFICIENT_FUNDS);
    }

    @Test
    void checksOwnershipBeforeFunds() {
        assertThat(policy.evaluate(null, null, new BigDecimal("1000000.00"), "JPY"))
                .contains(TransferRejectionReason.SOURCE_ACCOUNT_NOT_FOUND);
    }

    @Test
    void refusesNonPositiveAmounts() {
        Account source = account(USD, AccountStatus.ACTIVE, "100.00");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> policy.evaluate(source, account(USD), BigDecimal.ZERO, "USD"));
    }

    @Test
    void postsBalancedEntriesAndMovesTheMoney() {
        Account source = account(USD, AccountStatus.ACTIVE, "1000.00");
        Account destination = account(USD);
        UUID transferId = UUID.randomUUID();

        LedgerTransaction transaction = policy.post(source, destination, new BigDecimal("150.00"), "USD",
                transferId, "Dinner", NOW);

        assertThat(transaction.type()).isEqualTo(TransactionType.INTERNAL_TRANSFER);
        assertThat(transaction.transferId()).isEqualTo(transferId);
        assertThat(transaction.description()).isEqualTo("Dinner");
        assertThat(transaction.entries())
                .extracting(LedgerEntry::accountId, LedgerEntry::type, LedgerEntry::direction, LedgerEntry::counterparty)
                .containsExactly(
                        tuple(source.id(), EntryType.TRANSFER_OUT, Direction.DEBIT,
                                new Counterparty.Internal(destination.number())),
                        tuple(destination.id(), EntryType.TRANSFER_IN, Direction.CREDIT,
                                new Counterparty.Internal(source.number())));
        assertThat(source.balance()).isEqualTo(usd("850.00"));
        assertThat(destination.balance()).isEqualTo(usd("150.00"));
        assertThat(transaction.entries()).extracting(LedgerEntry::balanceAfter)
                .containsExactly(usd("850.00"), usd("150.00"));
    }

    @Test
    void usesADefaultDescriptionWhenNoneIsGiven() {
        LedgerTransaction transaction = policy.post(account(USD, AccountStatus.ACTIVE, "10.00"), account(USD),
                new BigDecimal("1.00"), "USD", UUID.randomUUID(), null, NOW);

        assertThat(transaction.description()).isEqualTo(InternalTransferPolicy.DEFAULT_DESCRIPTION);
    }

    @Test
    void refusesToPostATransferThatWouldBeRejected() {
        Account source = account(USD, AccountStatus.ACTIVE, "10.00");
        Account destination = account(USD);

        assertThatIllegalStateException().isThrownBy(() -> policy.post(source, destination,
                new BigDecimal("10.01"), "USD", UUID.randomUUID(), "Too much", NOW));
        assertThat(source.balance()).isEqualTo(usd("10.00"));
        assertThat(destination.balance()).isEqualTo(usd("0.00"));
    }

    private static Money usd(String amount) {
        return new Money(new BigDecimal(amount), USD);
    }

    private static Account account(Currency currency) {
        return account(currency, AccountStatus.ACTIVE, "0.00");
    }

    private static Account account(Currency currency, AccountStatus status, String balance) {
        return Account.restore(AccountId.newId(), AccountNumber.random(RANDOM), new OwnerId("owner"), currency, NOW,
                status, new Money(new BigDecimal(balance), currency), Money.zero(currency), 0);
    }
}

package com.novicebank.account.domain.transfer;

import com.novicebank.account.domain.account.Account;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.AccountNumber;
import com.novicebank.account.domain.account.AccountStatus;
import com.novicebank.account.domain.account.OwnerId;
import com.novicebank.account.domain.hold.FundHold;
import com.novicebank.account.domain.hold.FundHoldStatus;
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

class InterbankTransferPolicyTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final Instant NOW = Instant.parse("2026-12-20T10:15:00Z");
    private static final Random RANDOM = new Random(7);
    private static final Counterparty.External ACME = new Counterparty.External("ACMEBK01", "****1937");

    private final InterbankTransferPolicy policy = new InterbankTransferPolicy();

    @Test
    void allowsAReservationCoveredByTheAvailableBalance() {
        assertThat(policy.evaluate(account(AccountStatus.ACTIVE, "250.00"), new BigDecimal("250.00"), "USD"))
                .isEmpty();
    }

    @Test
    void rejectsAMissingSourceAccount() {
        assertThat(policy.evaluate(null, new BigDecimal("1.00"), "USD"))
                .contains(TransferRejectionReason.SOURCE_ACCOUNT_NOT_FOUND);
    }

    @ParameterizedTest
    @EnumSource(value = AccountStatus.class, names = "ACTIVE", mode = EnumSource.Mode.EXCLUDE)
    void rejectsASourceAccountThatIsNotActive(AccountStatus status) {
        assertThat(policy.evaluate(account(status, "100.00"), new BigDecimal("1.00"), "USD"))
                .contains(TransferRejectionReason.ACCOUNT_NOT_ACTIVE);
    }

    @Test
    void rejectsAnOrderInAnotherCurrency() {
        assertThat(policy.evaluate(account(AccountStatus.ACTIVE, "100.00"), new BigDecimal("1.00"), "EUR"))
                .contains(TransferRejectionReason.CURRENCY_MISMATCH);
    }

    @Test
    void comparesTheAmountWithTheAvailableBalance() {
        Account source = account(AccountStatus.ACTIVE, "100.00");
        source.placeHold(usd("60.00"));

        assertThat(policy.evaluate(source, new BigDecimal("40.01"), "USD"))
                .contains(TransferRejectionReason.INSUFFICIENT_FUNDS);
    }

    @Test
    void rejectsANonPositiveAmount() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                policy.evaluate(account(AccountStatus.ACTIVE, "1.00"), BigDecimal.ZERO, "USD"));
    }

    @Test
    void reservingPlacesAnActiveHold() {
        Account source = account(AccountStatus.ACTIVE, "1000.00");
        UUID transferId = UUID.randomUUID();

        FundHold hold = policy.reserve(source, transferId, new BigDecimal("250.00"), "USD", NOW);

        assertThat(hold.status()).isEqualTo(FundHoldStatus.ACTIVE);
        assertThat(hold.transferId()).isEqualTo(transferId);
        assertThat(hold.accountId()).isEqualTo(source.id());
        assertThat(hold.amount()).isEqualTo(usd("250.00"));
        assertThat(source.balance()).isEqualTo(usd("1000.00"));
        assertThat(source.availableBalance()).isEqualTo(usd("750.00"));
    }

    @Test
    void neverReservesWhatTheEvaluationRejects() {
        Account source = account(AccountStatus.ACTIVE, "10.00");

        assertThatIllegalStateException().isThrownBy(() ->
                policy.reserve(source, UUID.randomUUID(), new BigDecimal("10.01"), "USD", NOW));
        assertThat(source.heldBalance()).isEqualTo(Money.zero(USD));
    }

    @Test
    void capturingPostsABalancedTransactionAgainstTheClearingAccount() {
        Account source = account(AccountStatus.ACTIVE, "1000.00");
        FundHold hold = policy.reserve(source, UUID.randomUUID(), new BigDecimal("250.00"), "USD", NOW);
        AccountId clearing = AccountId.newId();

        LedgerTransaction transaction = policy.capture(hold, source, clearing, "Rent", ACME, NOW.plusSeconds(1));

        assertThat(transaction.type()).isEqualTo(TransactionType.INTERBANK_TRANSFER);
        assertThat(transaction.transferId()).isEqualTo(hold.transferId());
        assertThat(transaction.description()).isEqualTo("Rent");
        assertThat(transaction.entries())
                .extracting(LedgerEntry::accountId, LedgerEntry::type, LedgerEntry::direction, LedgerEntry::counterparty)
                .containsExactly(
                        tuple(source.id(), EntryType.TRANSFER_OUT, Direction.DEBIT, ACME),
                        tuple(clearing, EntryType.TRANSFER_IN, Direction.CREDIT, null));
        assertThat(transaction.entries().getFirst().balanceAfter()).isEqualTo(usd("750.00"));
        assertThat(transaction.entries().get(1).sequence()).isNull();
        assertThat(source.balance()).isEqualTo(usd("750.00"));
        assertThat(source.availableBalance()).isEqualTo(usd("750.00"));
        assertThat(hold.status()).isEqualTo(FundHoldStatus.CAPTURED);
        assertThat(hold.ledgerTransactionId()).isEqualTo(transaction.id());
    }

    @Test
    void usesADefaultDescriptionWhenTheOrderHasNone() {
        Account source = account(AccountStatus.ACTIVE, "10.00");
        FundHold hold = policy.reserve(source, UUID.randomUUID(), new BigDecimal("10.00"), "USD", NOW);

        assertThat(policy.capture(hold, source, AccountId.newId(), " ", ACME, NOW).description())
                .isEqualTo(InterbankTransferPolicy.DEFAULT_DESCRIPTION);
    }

    @Test
    void releasingRestoresTheAvailableBalanceWithoutPostings() {
        Account source = account(AccountStatus.ACTIVE, "1000.00");
        FundHold hold = policy.reserve(source, UUID.randomUUID(), new BigDecimal("250.00"), "USD", NOW);
        long sequence = source.lastSequence();

        policy.release(hold, source, NOW.plusSeconds(1));

        assertThat(source.availableBalance()).isEqualTo(usd("1000.00"));
        assertThat(source.lastSequence()).isEqualTo(sequence);
        assertThat(hold.status()).isEqualTo(FundHoldStatus.RELEASED);
    }

    @Test
    void neverSettlesAHoldTwiceOrOnAnotherAccount() {
        Account source = account(AccountStatus.ACTIVE, "1000.00");
        FundHold hold = policy.reserve(source, UUID.randomUUID(), new BigDecimal("250.00"), "USD", NOW);
        policy.release(hold, source, NOW);

        assertThatIllegalStateException().isThrownBy(() ->
                policy.capture(hold, source, AccountId.newId(), null, ACME, NOW));
        assertThatIllegalStateException().isThrownBy(() -> policy.release(hold, source, NOW));

        FundHold other = policy.reserve(source, UUID.randomUUID(), new BigDecimal("1.00"), "USD", NOW);
        assertThatIllegalArgumentException().isThrownBy(() ->
                policy.release(other, account(AccountStatus.ACTIVE, "1.00"), NOW));
    }

    private static Account account(AccountStatus status, String balance) {
        return Account.restore(AccountId.newId(), AccountNumber.random(RANDOM), new OwnerId("alice"), USD, NOW,
                status, usd(balance), Money.zero(USD), 1);
    }

    private static Money usd(String amount) {
        return new Money(new BigDecimal(amount), USD);
    }
}

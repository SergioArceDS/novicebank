package com.novicebank.account.api;

import com.novicebank.account.api.support.LedgerMessagingTest;
import com.novicebank.account.api.support.TestInfrastructure;
import com.novicebank.account.application.port.in.ReserveFundsCommand;
import com.novicebank.account.application.port.in.ReserveFundsUseCase;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.OwnerId;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@ExtendWith(OutputCaptureExtension.class)
class InterbankFundsIT extends LedgerMessagingTest {

    private static final String BANK = "ACMEBK01";
    private static final String MASKED_NUMBER = "****1937";

    @Autowired
    private ReserveFundsUseCase reserveFunds;

    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    void ca07_2_reservesFundsWithoutTouchingTheBalanceOrTheStatement() throws Exception {
        String alice = newCustomer();
        UUID source = funded(alice, "1000.00");
        UUID transferId = UUID.randomUUID();

        send(reserve(UUID.randomUUID(), transferId, alice, source, "250.00"));

        JsonNode payload = awaitEvent(transferId, "FundsReserved").get("payload");
        assertThat(payload.get("sourceAccountId").asString()).isEqualTo(source.toString());
        assertThat(payload.get("amount").asString()).isEqualTo("250.00");
        assertThat(payload.get("currency").asString()).isEqualTo("USD");
        assertThat(payload.get("holdId").asString()).isEqualTo(holdIdOf(transferId).toString());
        assertBalances(alice, source, "1000.00", "750.00");
        assertThat(latestEntry(alice, source).get("type").asString()).isEqualTo("DEMO_DEPOSIT");
        assertThat(holdStatusOf(transferId)).isEqualTo("ACTIVE");
    }

    @Test
    void ca07_1_capturesTheHoldAgainstTheClearingAccount() throws Exception {
        String alice = newCustomer();
        UUID source = funded(alice, "1000.00");
        UUID transferId = reserved(alice, source, "250.00");

        send(capture(UUID.randomUUID(), transferId, "Rent"));

        JsonNode payload = awaitEvent(transferId, "FundsCaptured").get("payload");
        assertThat(payload.get("sourceAccountId").asString()).isEqualTo(source.toString());
        assertThat(payload.get("amount").asString()).isEqualTo("250.00");
        assertThat(payload.get("ledgerTransactionId").asString()).isEqualTo(ledgerTransactionOf(transferId).toString());
        assertBalances(alice, source, "750.00", "750.00");
        assertThat(holdStatusOf(transferId)).isEqualTo("CAPTURED");

        JsonNode debit = latestEntry(alice, source);
        assertThat(debit.get("type").asString()).isEqualTo("TRANSFER_OUT");
        assertThat(debit.get("direction").asString()).isEqualTo("DEBIT");
        assertThat(debit.get("amount").asString()).isEqualTo("250.00");
        assertThat(debit.get("balanceAfter").asString()).isEqualTo("750.00");
        assertThat(debit.get("description").asString()).isEqualTo("Rent");
        assertThat(debit.get("counterpartyAccountNumber").asString()).isEqualTo(MASKED_NUMBER);
        assertThat(debit.get("counterpartyBankCode").asString()).isEqualTo(BANK);
        assertThat(debit.get("transferId").asString()).isEqualTo(transferId.toString());

        assertThat(clearingCreditOf(transferId)).isEqualByComparingTo("250.00");
        assertThat(jdbc.sql("""
                        SELECT sum(CASE e.direction WHEN 'CREDIT' THEN e.amount ELSE -e.amount END)
                        FROM ledger_entry e JOIN ledger_transaction t ON t.id = e.transaction_id
                        WHERE t.transfer_id = :id
                        """)
                .param("id", transferId).query(BigDecimal.class).single()).isEqualByComparingTo("0");
    }

    @Test
    void ca07_3_releasesTheHoldWithoutPostingAnything() throws Exception {
        String alice = newCustomer();
        UUID source = funded(alice, "1000.00");
        UUID transferId = reserved(alice, source, "250.00");

        send(release(UUID.randomUUID(), transferId));

        JsonNode payload = awaitEvent(transferId, "FundsReleased").get("payload");
        assertThat(payload.get("transferId").asString()).isEqualTo(transferId.toString());
        assertBalances(alice, source, "1000.00", "1000.00");
        assertThat(holdStatusOf(transferId)).isEqualTo("RELEASED");
        assertThat(ledgerTransactionsOf(transferId)).isZero();
    }

    @Test
    void ca07_4_rejectsAReservationThatNoLongerFits() throws Exception {
        String alice = newCustomer();
        UUID source = funded(alice, "100.00");
        UUID transferId = UUID.randomUUID();

        send(reserve(UUID.randomUUID(), transferId, alice, source, "150.00"));

        JsonNode payload = awaitEvent(transferId, "LedgerCommandRejected").get("payload");
        assertThat(payload.get("commandType").asString()).isEqualTo("ReserveFunds");
        assertThat(payload.get("reason").asString()).isEqualTo("INSUFFICIENT_FUNDS");
        assertBalances(alice, source, "100.00", "100.00");
        assertThat(holdsOf(transferId)).isZero();
    }

    @Test
    void rejectsAReservationOnAnotherCustomersAccount() throws Exception {
        String bob = newCustomer();
        UUID bobsAccount = funded(bob, "500.00");
        UUID transferId = UUID.randomUUID();

        send(reserve(UUID.randomUUID(), transferId, newCustomer(), bobsAccount, "100.00"));

        assertThat(awaitEvent(transferId, "LedgerCommandRejected").get("payload").get("reason").asString())
                .isEqualTo("SOURCE_ACCOUNT_NOT_FOUND");
        assertBalances(bob, bobsAccount, "500.00", "500.00");
    }

    @Test
    void rf07_25_keepsASingleHoldPerTransfer() throws Exception {
        String alice = newCustomer();
        UUID source = funded(alice, "1000.00");
        UUID transferId = reserved(alice, source, "250.00");

        send(reserve(UUID.randomUUID(), transferId, alice, source, "250.00"));

        await().atMost(TIMEOUT).until(() -> outboxCount(transferId, "FundsReserved") == 2);
        assertThat(holdsOf(transferId)).isOne();
        assertBalances(alice, source, "1000.00", "750.00");
    }

    @Test
    void ca07_8_appliesADuplicatedCaptureOnlyOnce(CapturedOutput output) throws Exception {
        String alice = newCustomer();
        UUID source = funded(alice, "1000.00");
        UUID transferId = reserved(alice, source, "250.00");
        UUID messageId = UUID.randomUUID();
        String message = capture(messageId, transferId, null);

        send(message);
        awaitEvent(transferId, "FundsCaptured");
        send(message);

        await().atMost(TIMEOUT).until(() -> output.getOut().contains("Discarded duplicate message " + messageId));
        assertThat(ledgerTransactionsOf(transferId)).isOne();
        assertBalances(alice, source, "750.00", "750.00");
    }

    @Test
    void rf07_23_publishesTheFinalEventAgainForARepeatedCommand() throws Exception {
        String alice = newCustomer();
        UUID source = funded(alice, "1000.00");
        UUID captured = reserved(alice, source, "100.00");
        UUID released = reserved(alice, source, "50.00");

        send(capture(UUID.randomUUID(), captured, null));
        send(release(UUID.randomUUID(), released));
        awaitEvent(captured, "FundsCaptured");
        awaitEvent(released, "FundsReleased");
        send(capture(UUID.randomUUID(), captured, null));
        send(release(UUID.randomUUID(), released));

        await().atMost(TIMEOUT).until(() -> outboxCount(captured, "FundsCaptured") == 2
                && outboxCount(released, "FundsReleased") == 2);
        assertThat(ledgerTransactionsOf(captured)).isOne();
        assertBalances(alice, source, "900.00", "900.00");
    }

    @Test
    void ca07_9_sendsACaptureOfAReleasedHoldToTheDeadLetterTopic(CapturedOutput output) throws Exception {
        String alice = newCustomer();
        UUID source = funded(alice, "1000.00");
        UUID transferId = reserved(alice, source, "250.00");
        send(release(UUID.randomUUID(), transferId));
        awaitEvent(transferId, "FundsReleased");
        double alertsBefore = inconsistentCommands("CaptureFunds");
        String message = capture(UUID.randomUUID(), transferId, null);

        send(message);

        assertThat(awaitRecord(deadLetters, transferId.toString()).value()).isEqualTo(message);
        assertBalances(alice, source, "1000.00", "1000.00");
        assertThat(holdStatusOf(transferId)).isEqualTo("RELEASED");
        assertThat(ledgerTransactionsOf(transferId)).isZero();
        assertThat(inconsistentCommands("CaptureFunds")).isEqualTo(alertsBefore + 1);
        assertThat(output.getOut()).contains("ALERT: CaptureFunds for transfer " + transferId)
                .doesNotContain("will be retried");
    }

    @Test
    void rf07_24_sendsAReleaseOfACapturedHoldToTheDeadLetterTopic() throws Exception {
        String alice = newCustomer();
        UUID source = funded(alice, "1000.00");
        UUID transferId = reserved(alice, source, "250.00");
        send(capture(UUID.randomUUID(), transferId, null));
        awaitEvent(transferId, "FundsCaptured");
        String message = release(UUID.randomUUID(), transferId);

        send(message);

        assertThat(awaitRecord(deadLetters, transferId.toString()).value()).isEqualTo(message);
        assertBalances(alice, source, "750.00", "750.00");
        assertThat(holdStatusOf(transferId)).isEqualTo("CAPTURED");
    }

    @Test
    void sendsACommandForATransferWithoutHoldToTheDeadLetterTopic() throws Exception {
        UUID transferId = UUID.randomUUID();
        String message = capture(UUID.randomUUID(), transferId, null);

        send(message);

        assertThat(awaitRecord(deadLetters, transferId.toString()).value()).isEqualTo(message);
        assertThat(ledgerTransactionsOf(transferId)).isZero();
    }

    @Test
    void rf07_21_capturesAnActiveHoldAfterTheAccountWasFrozen() throws Exception {
        String alice = newCustomer();
        UUID source = funded(alice, "1000.00");
        UUID transferId = reserved(alice, source, "250.00");
        jdbc.sql("UPDATE account SET status = 'FROZEN' WHERE id = :id").param("id", source).update();

        send(capture(UUID.randomUUID(), transferId, null));

        awaitEvent(transferId, "FundsCaptured");
        assertBalances(alice, source, "750.00", "750.00");
        assertThat(latestEntry(alice, source).get("description").asString()).isEqualTo("Interbank transfer");
    }

    @Test
    void neverSendsAFullExternalNumberThroughTheLedger(CapturedOutput output) throws Exception {
        String alice = newCustomer();
        UUID source = funded(alice, "1000.00");
        UUID transferId = reserved(alice, source, "250.00");
        String malformed = envelope(UUID.randomUUID(), "CaptureFunds", jsonMapper.createObjectNode()
                .put("transferId", transferId.toString())
                .put("counterpartyBankCode", BANK)
                .put("counterpartyAccountNumberMasked", "40021937"));

        kafka.send(TestInfrastructure.LEDGER_COMMANDS, transferId.toString(), malformed);

        assertThat(awaitRecord(deadLetters, transferId.toString()).value()).isEqualTo(malformed);
        assertThat(output.getOut()).doesNotContain("40021937").doesNotContain("will be retried");
        assertThat(holdStatusOf(transferId)).isEqualTo("ACTIVE");
    }

    @Test
    void neverHoldsMoreThanTheAvailableBalanceUnderConcurrentReservations() throws Exception {
        String alice = newCustomer();
        UUID source = funded(alice, "100.00");

        concurrently(10, index -> {
            reserveFunds.reserve(new ReserveFundsCommand(UUID.randomUUID(), UUID.randomUUID(), new OwnerId(alice),
                    new AccountId(source), new BigDecimal("20.00"), "USD"));
            return null;
        });

        assertBalances(alice, source, "100.00", "0.00");
        assertThat(jdbc.sql("SELECT count(*) FROM fund_hold WHERE account_id = :id AND status = 'ACTIVE'")
                .param("id", source).query(Long.class).single()).isEqualTo(5L);
    }

    private UUID funded(String owner, String amount) {
        UUID account = openAccount(owner, "USD");
        deposit(owner, account, amount, "USD");
        return account;
    }

    private UUID reserved(String owner, UUID source, String amount) throws Exception {
        UUID transferId = UUID.randomUUID();
        send(reserve(UUID.randomUUID(), transferId, owner, source, amount));
        awaitEvent(transferId, "FundsReserved");
        return transferId;
    }

    private String reserve(UUID messageId, UUID transferId, String initiator, UUID source, String amount) {
        return envelope(messageId, "ReserveFunds", jsonMapper.createObjectNode()
                .put("transferId", transferId.toString())
                .put("initiatorId", initiator)
                .put("sourceAccountId", source.toString())
                .put("amount", amount)
                .put("currency", "USD"));
    }

    private String capture(UUID messageId, UUID transferId, String description) {
        ObjectNode payload = jsonMapper.createObjectNode()
                .put("transferId", transferId.toString())
                .put("counterpartyBankCode", BANK)
                .put("counterpartyAccountNumberMasked", MASKED_NUMBER);
        if (description != null) {
            payload.put("description", description);
        }
        return envelope(messageId, "CaptureFunds", payload);
    }

    private String release(UUID messageId, UUID transferId) {
        return envelope(messageId, "ReleaseFunds", jsonMapper.createObjectNode()
                .put("transferId", transferId.toString()));
    }

    private void assertBalances(String owner, UUID accountId, String balance, String available) {
        JsonNode account = getAccount(owner, accountId);
        assertThat(account.get("balance").asString()).isEqualTo(balance);
        assertThat(account.get("availableBalance").asString()).isEqualTo(available);
    }

    private JsonNode latestEntry(String owner, UUID accountId) {
        return body(mvc.get().uri(ACCOUNTS + "/" + accountId + "/entries?limit=1").with(customer(owner)).exchange())
                .get("items").get(0);
    }

    private String holdStatusOf(UUID transferId) {
        return jdbc.sql("SELECT status FROM fund_hold WHERE transfer_id = :id")
                .param("id", transferId).query(String.class).single();
    }

    private UUID holdIdOf(UUID transferId) {
        return jdbc.sql("SELECT id FROM fund_hold WHERE transfer_id = :id")
                .param("id", transferId).query(UUID.class).single();
    }

    private long holdsOf(UUID transferId) {
        return jdbc.sql("SELECT count(*) FROM fund_hold WHERE transfer_id = :id")
                .param("id", transferId).query(Long.class).single();
    }

    private UUID ledgerTransactionOf(UUID transferId) {
        return jdbc.sql("SELECT id FROM ledger_transaction WHERE transfer_id = :id")
                .param("id", transferId).query(UUID.class).single();
    }

    private long ledgerTransactionsOf(UUID transferId) {
        return jdbc.sql("SELECT count(*) FROM ledger_transaction WHERE transfer_id = :id")
                .param("id", transferId).query(Long.class).single();
    }

    private BigDecimal clearingCreditOf(UUID transferId) {
        return jdbc.sql("""
                        SELECT e.amount FROM ledger_entry e
                        JOIN ledger_transaction t ON t.id = e.transaction_id
                        JOIN account a ON a.id = e.account_id
                        WHERE t.transfer_id = :id AND a.system_code = 'CLEARING_USD' AND e.direction = 'CREDIT'
                        """)
                .param("id", transferId).query(BigDecimal.class).single();
    }

    private long outboxCount(UUID transferId, String type) {
        return jdbc.sql("SELECT count(*) FROM outbox_message WHERE message_key = :key AND type = :type")
                .param("key", transferId.toString()).param("type", type).query(Long.class).single();
    }

    private double inconsistentCommands(String command) {
        Counter counter = meterRegistry.find("ledger.commands.inconsistent").tag("command", command).counter();
        return counter == null ? 0 : counter.count();
    }
}

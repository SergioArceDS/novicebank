package com.novicebank.notification.service;

import com.novicebank.notification.support.Mailpit;
import com.novicebank.notification.support.NotificationIntegrationTest;
import com.novicebank.notification.support.TestInfrastructure;
import com.novicebank.notification.support.TransferEvents;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class NoticeDispatchIT extends NotificationIntegrationTest {

    private static final Duration PAST_FIRST_RETRY = Duration.ofSeconds(11);
    private static final Duration SHORTER_THAN_THE_CLAIM_LEASE = Duration.ofMinutes(1);

    @Autowired
    private MeterRegistry meters;

    @Test
    void ca10_1_internalTransferEmailsBothCustomersWithoutPersonalDataInTheLogs(CapturedOutput output)
            throws Exception {
        TestCustomer alice = registeredCustomer();
        TestCustomer bob = registeredCustomer();
        UUID transferId = UUID.randomUUID();

        send(TransferEvents.internalCompleted(UUID.randomUUID(), transferId, alice.id(), bob.id()));

        Mailpit.Email sent = awaitEmails(alice.email(), 1).getFirst();
        Mailpit.Email received = awaitEmails(bob.email(), 1).getFirst();
        assertThat(sent.subject()).isEqualTo("Your transfer was sent");
        assertThat(sent.fromName()).isEqualTo("NoviceBank");
        assertThat(sent.fromAddress()).isEqualTo("no-reply@novicebank.test");
        assertThat(sent.to()).containsExactly(alice.email());
        assertThat(sent.text()).contains("Your transfer of 150.00 USD to account ****6594 was completed.")
                .contains("Reference: " + transferId).contains("Date: 2026-12-20 10:15 UTC");
        assertThat(received.subject()).isEqualTo("You received a transfer");
        assertThat(received.text()).contains("You received 150.00 USD in your account ****6594.");
        for (String type : List.of("TRANSFER_SENT", "TRANSFER_RECEIVED")) {
            Map<String, Object> notice = awaitStatus(transferId, type, "SENT");
            assertThat(notice.get("attempts")).isEqualTo(1);
            assertThat(notice.get("finished_at")).isNotNull();
        }
        assertThat(output.getAll()).doesNotContain(alice.email(), bob.email())
                .contains("TRANSFER_SENT for transfer " + transferId + " is now SENT");
    }

    @Test
    void ca10_2_rejectionEmailExplainsTheReasonInPlainWords() throws Exception {
        TestCustomer alice = registeredCustomer();

        send(TransferEvents.internalRejected(UUID.randomUUID(), UUID.randomUUID(), alice.id(),
                "INSUFFICIENT_FUNDS"));

        Mailpit.Email email = awaitEmails(alice.email(), 1).getFirst();
        assertThat(email.subject()).isEqualTo("Your transfer was not completed");
        assertThat(email.text()).contains("Reason: there were not enough funds in the source account.")
                .contains("The funds are available in your account again.");
    }

    @Test
    void ca10_3_underReviewEmailSaysTheFundsStayOnHold() throws Exception {
        TestCustomer alice = registeredCustomer();

        send(TransferEvents.underReview(UUID.randomUUID(), UUID.randomUUID(), alice.id()));

        Mailpit.Email email = awaitEmails(alice.email(), 1).getFirst();
        assertThat(email.subject()).isEqualTo("Your transfer is under review");
        assertThat(email.text()).contains("to account ****1937 (bank ACMEBK01) is under review")
                .contains("The funds stay on hold in your account until the review ends.");
    }

    @Test
    void ca10_4_interbankCompletedOnlyEmailsTheInitiator() throws Exception {
        TestCustomer alice = registeredCustomer();
        UUID transferId = UUID.randomUUID();

        send(TransferEvents.interbankCompleted(UUID.randomUUID(), transferId, alice.id()));

        assertThat(awaitEmails(alice.email(), 1).getFirst().text())
                .contains("Your transfer of 250.00 USD to account ****1937 (bank ACMEBK01) was completed.");
        awaitStatus(transferId, "TRANSFER_SENT", "SENT");
        assertThat(notices(transferId)).hasSize(1);
    }

    @Test
    void ca10_5_aDuplicatedEventSendsASingleEmail() throws Exception {
        TestCustomer alice = registeredCustomer();
        TestCustomer bob = registeredCustomer();
        UUID transferId = UUID.randomUUID();
        String message = TransferEvents.internalCompleted(UUID.randomUUID(), transferId, alice.id(), bob.id());

        send(message);
        awaitConsumed(send(message));
        awaitStatus(transferId, "TRANSFER_SENT", "SENT");
        awaitStatus(transferId, "TRANSFER_RECEIVED", "SENT");

        assertThat(mailpit.messagesTo(alice.email())).hasSize(1);
        assertThat(mailpit.messagesTo(bob.email())).hasSize(1);
    }

    @Test
    void ca10_6_mailServerDownKeepsNoticesPendingAndDeliversEachOnceWhenItReturns() throws Exception {
        TestCustomer alice = registeredCustomer();
        TestCustomer bob = registeredCustomer();
        UUID transferId = UUID.randomUUID();

        TestInfrastructure.pauseMailServer();
        try {
            send(TransferEvents.internalCompleted(UUID.randomUUID(), transferId, alice.id(), bob.id()));
            for (String type : List.of("TRANSFER_SENT", "TRANSFER_RECEIVED")) {
                awaitNotice(transferId, type, notice -> "PENDING".equals(notice.get("status"))
                        && (int) notice.get("attempts") >= 1 && isRetryScheduled(notice.get("next_attempt_at")));
            }
        } finally {
            TestInfrastructure.resumeMailServer();
        }
        clock.advance(PAST_FIRST_RETRY);

        awaitStatus(transferId, "TRANSFER_SENT", "SENT");
        awaitStatus(transferId, "TRANSFER_RECEIVED", "SENT");
        assertThat(awaitEmails(alice.email(), 1)).hasSize(1);
        assertThat(awaitEmails(bob.email(), 1)).hasSize(1);
    }

    @Test
    void ca10_8_keycloakNotAnsweringKeepsTheNoticePendingUntilItDoes() throws Exception {
        TestCustomer alice = registeredCustomer();
        UUID transferId = UUID.randomUUID();
        keycloak.makeUnavailable(alice.id());

        send(TransferEvents.underReview(UUID.randomUUID(), transferId, alice.id()));

        awaitNotice(transferId, "TRANSFER_UNDER_REVIEW", notice -> "PENDING".equals(notice.get("status"))
                && (int) notice.get("attempts") >= 1 && isRetryScheduled(notice.get("next_attempt_at")));
        assertThat(mailpit.messagesTo(alice.email())).isEmpty();

        keycloak.makeAvailable(alice.id());
        clock.advance(PAST_FIRST_RETRY);

        assertThat(awaitStatus(transferId, "TRANSFER_UNDER_REVIEW", "SENT").get("attempts"))
                .isEqualTo(keycloak.lookups(alice.id()));
        assertThat(awaitEmails(alice.email(), 1)).hasSize(1);
    }

    @Test
    void ca10_9_recipientsThatCannotBeReachedAreSkippedWithoutRetries() throws Exception {
        TestCustomer alice = registeredCustomer();
        String withoutEmail = "customer-" + UUID.randomUUID();
        String disabled = "customer-" + UUID.randomUUID();
        String unknown = "customer-" + UUID.randomUUID();
        keycloak.addUser(withoutEmail, null, true);
        keycloak.addUser(disabled, UUID.randomUUID() + "@novicebank.test", false);

        for (String recipient : List.of(withoutEmail, disabled, unknown)) {
            UUID transferId = UUID.randomUUID();
            send(TransferEvents.internalCompleted(UUID.randomUUID(), transferId, alice.id(), recipient));
            Map<String, Object> notice = awaitStatus(transferId, "TRANSFER_RECEIVED", "SKIPPED");
            assertThat(notice.get("attempts")).isEqualTo(1);
            assertThat(notice.get("finished_at")).isNotNull();
        }
        clock.advance(Duration.ofHours(1));
        awaitEmails(alice.email(), 3);

        assertThat(List.of(withoutEmail, disabled, unknown)).allSatisfy(recipient ->
                assertThat(keycloak.lookups(recipient)).isEqualTo(1));
    }

    @Test
    void ca10_10_failsAfterTwentyFourHoursWithAnAlertAndAMetric(CapturedOutput output) throws Exception {
        TestCustomer alice = registeredCustomer();
        UUID transferId = UUID.randomUUID();
        keycloak.makeUnavailable(alice.id());
        double failedBefore = failedCount("TRANSFER_UNDER_REVIEW");

        try {
            send(TransferEvents.underReview(UUID.randomUUID(), transferId, alice.id()));
            awaitNotice(transferId, "TRANSFER_UNDER_REVIEW", notice -> (int) notice.get("attempts") >= 1
                    && isRetryScheduled(notice.get("next_attempt_at")));
            clock.advance(Duration.ofHours(25));

            Map<String, Object> notice = awaitStatus(transferId, "TRANSFER_UNDER_REVIEW", "FAILED");
            assertThat(notice.get("finished_at")).isNotNull();
            assertThat(failedCount("TRANSFER_UNDER_REVIEW")).isEqualTo(failedBefore + 1);
            assertThat(output.getAll()).contains("ALERT: notice " + notice.get("id"))
                    .contains("Keycloak did not answer the user lookup (status 503)");
            assertThat(mailpit.messagesTo(alice.email())).isEmpty();
        } finally {
            keycloak.makeAvailable(alice.id());
        }
    }

    @Test
    void theServiceTokenIsReusedAndRenewedWhenKeycloakRejectsIt() throws Exception {
        TestCustomer alice = registeredCustomer();
        TestCustomer bob = registeredCustomer();
        send(TransferEvents.underReview(UUID.randomUUID(), UUID.randomUUID(), alice.id()));
        awaitEmails(alice.email(), 1);
        int issued = keycloak.tokensIssued();

        send(TransferEvents.underReview(UUID.randomUUID(), UUID.randomUUID(), bob.id()));
        awaitEmails(bob.email(), 1);
        assertThat(keycloak.tokensIssued()).isEqualTo(issued);

        keycloak.revokeTokens();
        TestCustomer carol = registeredCustomer();
        UUID transferId = UUID.randomUUID();
        send(TransferEvents.underReview(UUID.randomUUID(), transferId, carol.id()));

        assertThat(awaitStatus(transferId, "TRANSFER_UNDER_REVIEW", "SENT").get("attempts")).isEqualTo(1);
        assertThat(keycloak.tokensIssued()).isEqualTo(issued + 1);
    }

    @Test
    void addressesAreCachedForTenMinutes() throws Exception {
        TestCustomer alice = registeredCustomer();
        send(TransferEvents.underReview(UUID.randomUUID(), UUID.randomUUID(), alice.id()));
        awaitEmails(alice.email(), 1);
        send(TransferEvents.underReview(UUID.randomUUID(), UUID.randomUUID(), alice.id()));
        awaitEmails(alice.email(), 2);
        assertThat(keycloak.lookups(alice.id())).isEqualTo(1);

        clock.advance(Duration.ofMinutes(11));
        send(TransferEvents.underReview(UUID.randomUUID(), UUID.randomUUID(), alice.id()));
        awaitEmails(alice.email(), 3);

        assertThat(keycloak.lookups(alice.id())).isEqualTo(2);
    }

    private boolean isRetryScheduled(Object timestamp) {
        Instant nextAttemptAt = ((Timestamp) timestamp).toInstant();
        Instant now = clock.peek();
        return nextAttemptAt.isAfter(now) && nextAttemptAt.isBefore(now.plus(SHORTER_THAN_THE_CLAIM_LEASE));
    }

    private double failedCount(String type) {
        Counter counter = meters.find(NoticeDispatchService.FAILED_METRIC).tag("type", type).counter();
        return counter == null ? 0 : counter.count();
    }
}

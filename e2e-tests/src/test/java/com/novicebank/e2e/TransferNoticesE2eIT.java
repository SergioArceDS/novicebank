package com.novicebank.e2e;

import com.novicebank.e2e.support.Mailbox.Email;
import com.novicebank.e2e.support.ServiceLogs;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;

class TransferNoticesE2eIT extends InterbankE2eTest {

    private static final String ALICE = "alice@novicebank.test";
    private static final String BOB = "bob@novicebank.test";
    private static final String SENT = "Your transfer was sent";
    private static final String RECEIVED = "You received a transfer";

    @AfterEach
    void restoreNotices() {
        environment.resumeMailServer();
        environment.startNotificationService();
    }

    @Test
    void ca10_1_ca10_10_emailsBothCustomersOfAnInternalTransferWithoutPersonalDataInTheLogs() {
        UUID source = alice.openAccountWith("1000.00");
        String sourceNumber = alice.numberOf(source);
        String destinationNumber = bob.numberOf(bob.openAccount());

        UUID id = accept(alice.transfer(source, destinationNumber, "150.00", UUID.randomUUID()));
        awaitStatus(alice, id, "COMPLETED");

        List<Email> emails = awaitEmails(id, 2);
        assertThat(emails).extracting(Email::to, Email::subject)
                .containsExactlyInAnyOrder(tuple(List.of(ALICE), SENT),
                        tuple(List.of(BOB), RECEIVED));
        assertThat(emailTo(emails, ALICE).text())
                .contains("Your transfer of 150.00 USD to account " + lastFour(destinationNumber) + " was completed.");
        assertThat(emailTo(emails, BOB).text())
                .contains("You received 150.00 USD in your account " + lastFour(destinationNumber) + ".");
        assertThat(emails).allSatisfy(email -> assertThat(email.text())
                .contains("Reference: " + id)
                .doesNotContain(sourceNumber, destinationNumber));

        awaitNotices(id, "TRANSFER_RECEIVED|SENT", "TRANSFER_SENT|SENT");
        assertThat(ServiceLogs.content(environment.notificationService().log()))
                .contains("TRANSFER_SENT for transfer " + id + " is now SENT")
                .doesNotContain(ALICE, BOB, sourceNumber, destinationNumber);
    }

    @Test
    void ca10_3_emailsTheInitiatorWhenAnInterbankTransferGoesToManualReview() {
        UUID source = alice.openAccountWith("1000.00");

        UUID id = accept(alice.interbankTransfer(source, BANK, externalAccount("9004"), "250.00",
                UUID.randomUUID()));
        awaitStatus(alice, id, "MANUAL_REVIEW");

        Email email = awaitEmails(id, 1).getFirst();
        assertThat(email.to()).containsExactly(ALICE);
        assertThat(email.subject()).isEqualTo("Your transfer is under review");
        assertThat(email.text()).contains("(bank " + BANK + ") is under review")
                .contains("The funds stay on hold in your account until the review ends.");
    }

    @Test
    void ca10_4_onlyEmailsTheInitiatorOfACompletedInterbankTransfer() {
        UUID source = alice.openAccountWith("1000.00");

        UUID id = accept(alice.interbankTransfer(source, BANK, externalAccount(ACCEPTED_SUFFIX), "250.00",
                UUID.randomUUID()));
        awaitStatus(alice, id, "COMPLETED");

        Email email = awaitEmails(id, 1).getFirst();
        assertThat(email.to()).containsExactly(ALICE);
        assertThat(email.subject()).isEqualTo(SENT);
        assertThat(email.text()).contains("to account ****" + ACCEPTED_SUFFIX + " (bank " + BANK + ") was completed.");
        awaitNotices(id, "TRANSFER_SENT|SENT");
    }

    @Test
    void ca10_6_keepsNoticesPendingWhileTheMailServerIsDownAndDeliversEachOnceWhenItReturns() {
        UUID source = alice.openAccountWith("1000.00");
        String destinationNumber = bob.numberOf(bob.openAccount());
        environment.pauseMailServer();

        UUID id = accept(alice.transfer(source, destinationNumber, "20.00", UUID.randomUUID()));
        awaitStatus(alice, id, "COMPLETED");
        await().atMost(TIMEOUT).until(() -> environment.notificationDatabase().rows(
                "SELECT type FROM notice WHERE transfer_id = '" + id + "' AND status = 'PENDING' AND attempts >= 2"
        ).size() == 2);

        environment.resumeMailServer();

        awaitNotices(id, "TRANSFER_RECEIVED|SENT", "TRANSFER_SENT|SENT");
        assertThat(environment.mailbox().emailsAbout(id)).extracting(Email::to)
                .containsExactlyInAnyOrder(List.of(ALICE), List.of(BOB));
    }

    @Test
    void ca10_7_emailsBothCustomersOnceNotificationServiceComesBack() {
        UUID source = alice.openAccountWith("1000.00");
        String destinationNumber = bob.numberOf(bob.openAccount());
        environment.stopNotificationService();

        UUID id = accept(alice.transfer(source, destinationNumber, "30.00", UUID.randomUUID()));
        awaitStatus(alice, id, "COMPLETED");
        assertThat(environment.mailbox().emailsAbout(id)).isEmpty();

        environment.startNotificationService();

        assertThat(awaitEmails(id, 2)).extracting(Email::to, Email::subject)
                .containsExactlyInAnyOrder(tuple(List.of(ALICE), SENT),
                        tuple(List.of(BOB), RECEIVED));
    }

    private static List<Email> awaitEmails(UUID transferId, int count) {
        return await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(500))
                .until(() -> environment.mailbox().emailsAbout(transferId), emails -> emails.size() >= count);
    }

    private static void awaitNotices(UUID transferId, String... typeAndStatus) {
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(500)).until(() -> environment.notificationDatabase()
                .rows("SELECT type, status FROM notice WHERE transfer_id = '" + transferId + "' ORDER BY type")
                .equals(List.of(typeAndStatus)));
    }

    private static Email emailTo(List<Email> emails, String address) {
        return emails.stream().filter(email -> email.to().contains(address)).findFirst().orElseThrow();
    }

    private static String lastFour(String accountNumber) {
        return "****" + accountNumber.substring(accountNumber.length() - 4);
    }
}

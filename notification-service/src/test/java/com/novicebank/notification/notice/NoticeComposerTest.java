package com.novicebank.notification.notice;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class NoticeComposerTest {

    private static final UUID TRANSFER = UUID.fromString("1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b");
    private static final Instant OCCURRED_AT = Instant.parse("2026-12-20T10:15:42Z");

    @Test
    void rejectedInterbankMatchesTheSpecifiedText() {
        NoticeMessage message = NoticeComposer.compose(notice(NoticeType.TRANSFER_REJECTED, TransferType.INTERBANK,
                "BENEFICIARY_ACCOUNT_NOT_FOUND"));

        assertThat(message.subject()).isEqualTo("Your transfer was not completed");
        assertThat(message.body()).isEqualTo("""
                Hello,

                Your transfer of 250.00 USD to account ****1937 (bank ACMEBK01) was not completed.
                Reason: the beneficiary account does not exist.
                The funds are available in your account again.

                Reference: 1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b
                Date: 2026-12-20 10:15 UTC

                This is an automated message. Please do not reply.
                """);
    }

    @Test
    void sentInternalNamesTheMaskedDestinationWithoutBank() {
        NoticeMessage message = NoticeComposer.compose(notice(NoticeType.TRANSFER_SENT, TransferType.INTERNAL, null));

        assertThat(message.subject()).isEqualTo("Your transfer was sent");
        assertThat(message.body()).contains("Your transfer of 250.00 USD to account ****1937 was completed.")
                .doesNotContain("bank");
    }

    @Test
    void receivedTellsTheBeneficiaryWhichOfTheirAccountsWasCredited() {
        NoticeMessage message = NoticeComposer.compose(notice(NoticeType.TRANSFER_RECEIVED, TransferType.INTERNAL,
                null));

        assertThat(message.subject()).isEqualTo("You received a transfer");
        assertThat(message.body()).contains("You received 250.00 USD in your account ****1937.");
    }

    @Test
    void underReviewExplainsThatTheFundsStayOnHold() {
        NoticeMessage message = NoticeComposer.compose(notice(NoticeType.TRANSFER_UNDER_REVIEW,
                TransferType.INTERBANK, null));

        assertThat(message.subject()).isEqualTo("Your transfer is under review");
        assertThat(message.body()).contains("(bank ACMEBK01) is under review")
                .contains("The funds stay on hold in your account until the review ends.");
    }

    @ParameterizedTest
    @EnumSource(NoticeType.class)
    void noMessageCarriesMoreThanTheLastFourDigits(NoticeType type) {
        NoticeMessage message = NoticeComposer.compose(notice(type, TransferType.INTERBANK,
                type == NoticeType.TRANSFER_REJECTED ? "INSUFFICIENT_FUNDS" : null));

        assertThat(message.body()).doesNotContainPattern("[0-9]{5,}").doesNotContain("@")
                .endsWith("This is an automated message. Please do not reply.\n");
    }

    @Test
    void everyKnownReasonHasItsOwnSentenceAndUnknownOnesFallBack() {
        assertThat(NoticeComposer.reason("INSUFFICIENT_FUNDS"))
                .isEqualTo("there were not enough funds in the source account");
        assertThat(NoticeComposer.reason("DISCARDED_BY_OPERATOR")).contains("cancelled after a review");
        assertThat(NoticeComposer.reason("SOMETHING_NEW")).isEqualTo("the transfer could not be processed");
        assertThat(NoticeComposer.reason(null)).isEqualTo("the transfer could not be processed");
    }

    private static Notice notice(NoticeType type, TransferType transferType, String reason) {
        return new Notice(UUID.randomUUID(), TRANSFER, type, "alice", transferType, new BigDecimal("250.00"),
                "USD", "********1937", transferType == TransferType.INTERBANK ? "ACMEBK01" : null, reason,
                OCCURRED_AT, 1, OCCURRED_AT);
    }
}

package com.novicebank.notification.notice;

import org.jspecify.annotations.Nullable;

import java.math.RoundingMode;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;

public final class NoticeComposer {

    static final String GREETING = "Hello,\n\n";
    static final String FOOTER = "\nThis is an automated message. Please do not reply.\n";

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'")
            .withZone(ZoneOffset.UTC);
    private static final int VISIBLE_DIGITS = 4;
    private static final String MASK = "****";
    private static final String UNKNOWN_REASON = "the transfer could not be processed";
    private static final Map<String, String> REASONS = Map.ofEntries(
            Map.entry("SOURCE_ACCOUNT_NOT_FOUND", "the source account could not be found"),
            Map.entry("DESTINATION_ACCOUNT_NOT_FOUND",
                    "the destination account does not exist or cannot receive transfers"),
            Map.entry("ACCOUNT_NOT_ACTIVE", "the source account is not active"),
            Map.entry("SAME_ACCOUNT", "the source and destination accounts are the same"),
            Map.entry("CURRENCY_MISMATCH", "the accounts do not use the same currency"),
            Map.entry("INSUFFICIENT_FUNDS", "there were not enough funds in the source account"),
            Map.entry("BENEFICIARY_ACCOUNT_NOT_FOUND", "the beneficiary account does not exist"),
            Map.entry("BENEFICIARY_BANK_REJECTED", "the beneficiary bank rejected the payment"),
            Map.entry("DISCARDED_BY_OPERATOR",
                    "the beneficiary bank could not confirm it, so it was cancelled after a review"));

    private NoticeComposer() {
    }

    public static NoticeMessage compose(Notice notice) {
        return switch (notice.type()) {
            case TRANSFER_SENT -> message(notice, "Your transfer was sent",
                    "Your transfer of " + money(notice) + " to " + destination(notice) + " was completed.\n");
            case TRANSFER_RECEIVED -> message(notice, "You received a transfer",
                    "You received " + money(notice) + " in your account " + masked(notice) + ".\n");
            case TRANSFER_REJECTED -> message(notice, "Your transfer was not completed",
                    "Your transfer of " + money(notice) + " to " + destination(notice) + " was not completed.\n"
                            + "Reason: " + reason(notice.rejectionReason()) + ".\n"
                            + "The funds are available in your account again.\n");
            case TRANSFER_UNDER_REVIEW -> message(notice, "Your transfer is under review",
                    "Your transfer of " + money(notice) + " to " + destination(notice)
                            + " is under review because the beneficiary bank has not confirmed it yet.\n"
                            + "The funds stay on hold in your account until the review ends.\n"
                            + "We will email you again when it is resolved.\n");
        };
    }

    static String reason(@Nullable String code) {
        return code == null ? UNKNOWN_REASON : REASONS.getOrDefault(code, UNKNOWN_REASON);
    }

    private static NoticeMessage message(Notice notice, String subject, String summary) {
        String body = GREETING + summary + "\n"
                + "Reference: " + notice.transferId() + "\n"
                + "Date: " + DATE.format(notice.occurredAt()) + "\n"
                + FOOTER;
        return new NoticeMessage(subject, body);
    }

    private static String money(Notice notice) {
        return notice.amount().setScale(2, RoundingMode.UNNECESSARY).toPlainString() + " " + notice.currency();
    }

    private static String destination(Notice notice) {
        String account = "account " + masked(notice);
        return notice.destinationBankCode() == null ? account
                : account + " (bank " + notice.destinationBankCode() + ")";
    }

    private static String masked(Notice notice) {
        String number = notice.destinationAccountMasked();
        return MASK + number.substring(number.length() - VISIBLE_DIGITS);
    }
}

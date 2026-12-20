package com.novicebank.transfer.infrastructure.out.messaging;

import com.novicebank.transfer.application.port.out.TransferEvents;
import com.novicebank.transfer.domain.transfer.BankCode;
import com.novicebank.transfer.domain.transfer.CreditedAccount;
import com.novicebank.transfer.domain.transfer.Transfer;
import com.novicebank.transfer.infrastructure.config.MessagingProperties;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;

@Component
class OutboxTransferEvents implements TransferEvents {

    static final String TRANSFER_COMPLETED = "TransferCompleted";
    static final String TRANSFER_REJECTED = "TransferRejected";
    static final String TRANSFER_UNDER_REVIEW = "TransferUnderReview";

    private final OutboxWriter outbox;
    private final MessagingProperties properties;

    OutboxTransferEvents(OutboxWriter outbox, MessagingProperties properties) {
        this.outbox = outbox;
        this.properties = properties;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void completed(Transfer transfer, @Nullable CreditedAccount creditedAccount) {
        enqueue(TRANSFER_COMPLETED, transfer, new TransferCompletedPayload(
                transfer.id().value().toString(),
                transfer.type().name(),
                transfer.initiator().value(),
                transfer.sourceAccountId().toString(),
                transfer.maskedDestinationAccountNumber(),
                creditedAccount == null ? null : creditedAccount.owner().value(),
                creditedAccount == null ? null : creditedAccount.accountId().toString(),
                bankCodeOf(transfer),
                transfer.amount().toPlainString(),
                transfer.currency().getCurrencyCode(),
                finishedAt(transfer)));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void rejected(Transfer transfer) {
        enqueue(TRANSFER_REJECTED, transfer, new TransferRejectedPayload(
                transfer.id().value().toString(),
                transfer.type().name(),
                transfer.initiator().value(),
                transfer.sourceAccountId().toString(),
                transfer.maskedDestinationAccountNumber(),
                bankCodeOf(transfer),
                transfer.amount().toPlainString(),
                transfer.currency().getCurrencyCode(),
                Objects.requireNonNull(transfer.rejectionReason(), "rejectionReason"),
                finishedAt(transfer)));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void underReview(Transfer transfer) {
        enqueue(TRANSFER_UNDER_REVIEW, transfer, new TransferUnderReviewPayload(
                transfer.id().value().toString(),
                transfer.type().name(),
                transfer.initiator().value(),
                transfer.sourceAccountId().toString(),
                transfer.maskedDestinationAccountNumber(),
                bankCodeOf(transfer),
                transfer.amount().toPlainString(),
                transfer.currency().getCurrencyCode(),
                transfer.statusChangedAt()));
    }

    private void enqueue(String type, Transfer transfer, Object payload) {
        outbox.enqueue(properties.transferEventsTopic(), type, transfer.id().value(), payload);
    }

    private static @Nullable String bankCodeOf(Transfer transfer) {
        BankCode bankCode = transfer.destinationBankCode();
        return bankCode == null ? null : bankCode.value();
    }

    private static Instant finishedAt(Transfer transfer) {
        return Objects.requireNonNull(transfer.completedAt(), "completedAt");
    }
}

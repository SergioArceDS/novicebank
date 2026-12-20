package com.novicebank.notification.messaging;

import com.novicebank.notification.notice.NoticeDraft;
import com.novicebank.notification.notice.NoticeType;
import com.novicebank.notification.notice.TransferEvent;
import com.novicebank.notification.notice.TransferType;
import com.novicebank.notification.support.MessageContracts;
import com.novicebank.notification.support.TransferEvents;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class TransferEventReaderTest {

    private static final UUID MESSAGE = UUID.randomUUID();
    private static final UUID TRANSFER = UUID.randomUUID();

    private final TransferEventReader reader = new TransferEventReader(JsonMapper.builder().build());

    @Test
    void readsInternalCompleted() {
        String message = TransferEvents.internalCompleted(MESSAGE, TRANSFER, "alice", "bob");
        MessageContracts.assertConforms(message);

        TransferEvent event = reader.read(message).orElseThrow();

        assertThat(event).isInstanceOf(TransferEvent.Completed.class);
        assertThat(event.messageId()).isEqualTo(MESSAGE);
        assertThat(event.fact().transferId()).isEqualTo(TRANSFER);
        assertThat(event.fact().type()).isEqualTo(TransferType.INTERNAL);
        assertThat(event.fact().amount()).isEqualByComparingTo(new BigDecimal("150.00"));
        assertThat(event.fact().currency()).isEqualTo("USD");
        assertThat(event.fact().destinationAccountMasked()).isEqualTo("********6594");
        assertThat(event.fact().destinationBankCode()).isNull();
        assertThat(event.fact().occurredAt()).isEqualTo(Instant.parse(TransferEvents.OCCURRED_AT));
        assertThat(event.notices()).containsExactly(
                new NoticeDraft(NoticeType.TRANSFER_SENT, "alice"),
                new NoticeDraft(NoticeType.TRANSFER_RECEIVED, "bob"));
    }

    @Test
    void readsInterbankCompleted() {
        String message = TransferEvents.interbankCompleted(MESSAGE, TRANSFER, "alice");
        MessageContracts.assertConforms(message);

        TransferEvent event = reader.read(message).orElseThrow();

        assertThat(event.fact().destinationBankCode()).isEqualTo("ACMEBK01");
        assertThat(event.notices()).containsExactly(new NoticeDraft(NoticeType.TRANSFER_SENT, "alice"));
    }

    @Test
    void readsRejectedWithItsReason() {
        String message = TransferEvents.interbankRejected(MESSAGE, TRANSFER, "alice", "BENEFICIARY_ACCOUNT_NOT_FOUND");
        MessageContracts.assertConforms(message);

        TransferEvent event = reader.read(message).orElseThrow();

        assertThat(event).isInstanceOf(TransferEvent.Rejected.class);
        assertThat(event.rejectionReason()).isEqualTo("BENEFICIARY_ACCOUNT_NOT_FOUND");
    }

    @Test
    void readsUnderReview() {
        String message = TransferEvents.underReview(MESSAGE, TRANSFER, "alice");
        MessageContracts.assertConforms(message);

        TransferEvent event = reader.read(message).orElseThrow();

        assertThat(event).isInstanceOf(TransferEvent.UnderReview.class);
        assertThat(event.notices()).containsExactly(new NoticeDraft(NoticeType.TRANSFER_UNDER_REVIEW, "alice"));
    }

    @Test
    void ignoresTypesWithoutNotice() {
        String message = TransferEvents.edit(TransferEvents.underReview(MESSAGE, TRANSFER, "alice"),
                node -> node.put("type", "TransferAccepted").put("schemaVersion", 7));

        assertThat(reader.read(message)).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("malformedMessages")
    void rejectsMalformedMessages(String message) {
        assertThatExceptionOfType(MalformedMessageException.class).isThrownBy(() -> reader.read(message));
    }

    @Test
    void rejectsMessagesWithoutValueOrJson() {
        assertThatExceptionOfType(MalformedMessageException.class).isThrownBy(() -> reader.read(null));
        assertThatExceptionOfType(MalformedMessageException.class).isThrownBy(() -> reader.read("{not json"));
        assertThatExceptionOfType(MalformedMessageException.class).isThrownBy(() -> reader.read("[]"));
    }

    static Stream<String> malformedMessages() {
        String completed = TransferEvents.internalCompleted(MESSAGE, TRANSFER, "alice", "bob");
        String interbank = TransferEvents.interbankCompleted(MESSAGE, TRANSFER, "alice");
        return Stream.of(
                envelope(completed, node -> node.put("schemaVersion", 2)),
                envelope(completed, node -> node.put("messageId", "not-a-uuid")),
                payload(completed, node -> node.remove("initiatorId")),
                payload(completed, node -> node.remove("destinationOwnerId")),
                payload(completed, node -> node.put("destinationAccountNumberMasked", "393962616594")),
                payload(completed, node -> node.put("amount", "ten")),
                payload(completed, node -> node.put("type", "WIRE")),
                payload(completed, node -> node.put("completedAt", "yesterday")),
                payload(completed, node -> node.put("destinationOwnerId", 42)),
                payload(interbank, node -> node.remove("destinationBankCode")),
                payload(interbank, node -> node.put("destinationOwnerId", "bob")),
                payload(TransferEvents.interbankRejected(MESSAGE, TRANSFER, "alice", "X"),
                        node -> node.put("reason", "lower case")),
                payload(TransferEvents.internalRejected(MESSAGE, TRANSFER, "alice", "INSUFFICIENT_FUNDS"),
                        node -> node.put("destinationBankCode", "ACMEBK01")),
                payload(TransferEvents.underReview(MESSAGE, TRANSFER, "alice"),
                        node -> node.put("type", "INTERNAL").remove("destinationBankCode")));
    }

    private static String envelope(String message, Consumer<ObjectNode> change) {
        return TransferEvents.edit(message, change);
    }

    private static String payload(String message, Consumer<ObjectNode> change) {
        return TransferEvents.edit(message, node -> change.accept((ObjectNode) node.get("payload")));
    }
}

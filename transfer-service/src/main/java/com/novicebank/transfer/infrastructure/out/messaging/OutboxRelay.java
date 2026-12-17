package com.novicebank.transfer.infrastructure.out.messaging;

import com.novicebank.transfer.infrastructure.config.MessagingProperties;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component
class OutboxRelay {

    static final String TYPE_HEADER = "type";

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final long SEND_TIMEOUT_SECONDS = 10;

    private final JdbcClient jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate transactions;
    private final TraceContext traceContext;
    private final MessagingProperties properties;
    private final Clock clock;

    OutboxRelay(JdbcClient jdbc, KafkaTemplate<String, String> kafka, TransactionTemplate transactions,
                TraceContext traceContext, MessagingProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.transactions = transactions;
        this.traceContext = traceContext;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${novicebank.messaging.outbox-poll-interval}")
    void publishPending() {
        try {
            int published;
            do {
                published = Objects.requireNonNull(transactions.execute(status -> publishBatch()));
            } while (published == properties.outboxBatchSize());
        } catch (RuntimeException e) {
            log.warn("Outbox publication failed and will be retried on the next poll", e);
        }
    }

    private int publishBatch() {
        List<PendingMessage> pending = jdbc.sql("""
                        SELECT id, topic, message_key, type, CAST(payload AS text) AS payload, traceparent
                        FROM outbox_message
                        WHERE published_at IS NULL
                        ORDER BY created_at
                        LIMIT :batchSize
                        FOR UPDATE SKIP LOCKED
                        """)
                .param("batchSize", properties.outboxBatchSize())
                .query((resultSet, rowNumber) -> new PendingMessage(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getString("topic"),
                        resultSet.getString("message_key"),
                        resultSet.getString("type"),
                        resultSet.getString("payload"),
                        resultSet.getString("traceparent")))
                .list();
        if (pending.isEmpty()) {
            return 0;
        }

        List<CompletableFuture<SendResult<String, String>>> sends = new ArrayList<>();
        for (PendingMessage message : pending) {
            sends.add(traceContext.continueTrace(message.traceparent(), "outbox publish", () -> send(message)));
        }
        awaitAll(sends);

        jdbc.sql("UPDATE outbox_message SET published_at = :publishedAt WHERE id IN (:ids)")
                .param("publishedAt", OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC))
                .param("ids", pending.stream().map(PendingMessage::id).toList())
                .update();
        log.debug("Published {} outbox messages", pending.size());
        return pending.size();
    }

    private CompletableFuture<SendResult<String, String>> send(PendingMessage message) {
        ProducerRecord<String, String> record = new ProducerRecord<>(message.topic(), message.key(), message.payload());
        record.headers().add(TYPE_HEADER, message.type().getBytes(StandardCharsets.UTF_8));
        return kafka.send(record);
    }

    private static void awaitAll(List<CompletableFuture<SendResult<String, String>>> sends) {
        try {
            CompletableFuture.allOf(sends.toArray(CompletableFuture[]::new))
                    .get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while publishing outbox messages", e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("Could not publish outbox messages; they will be retried", e);
        }
    }

    private record PendingMessage(UUID id, String topic, String key, String type, String payload,
                                  @Nullable String traceparent) {
    }
}

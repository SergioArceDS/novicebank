package com.novicebank.notification.config;

import com.novicebank.notification.messaging.MalformedMessageException;
import org.apache.kafka.common.TopicPartition;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.util.backoff.ExponentialBackOff;

import java.util.List;

@Configuration(proxyBeanMethods = false)
class KafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConfig.class);
    private static final double BACKOFF_MULTIPLIER = 2.0;
    private static final List<Class<? extends Exception>> NOT_RETRYABLE = List.of(MalformedMessageException.class,
            DeserializationException.class);

    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaOperations<?, ?> kafka, MessagingProperties properties) {
        DeadLetterPublishingRecoverer deadLetters = new DeadLetterPublishingRecoverer(kafka,
                (record, exception) -> new TopicPartition(record.topic() + properties.deadLetterSuffix(),
                        record.partition()));

        ExponentialBackOff backOff = new ExponentialBackOff(properties.retryInitialInterval().toMillis(),
                BACKOFF_MULTIPLIER);
        backOff.setMaxInterval(properties.retryMaxInterval().toMillis());
        backOff.setMaxAttempts(properties.maxRetries());

        DefaultErrorHandler handler = new DefaultErrorHandler((record, exception) -> {
            log.error("Sending record {}-{}@{} to the dead-letter topic", record.topic(), record.partition(),
                    record.offset(), exception);
            deadLetters.accept(record, exception);
        }, backOff);
        NOT_RETRYABLE.forEach(handler::addNotRetryableExceptions);
        handler.setRetryListeners((record, exception, attempt) -> {
            if (isRetryable(exception)) {
                log.warn("Attempt {} to process record {}-{}@{} failed and will be retried", attempt,
                        record.topic(), record.partition(), record.offset(), exception);
            }
        });
        return handler;
    }

    private static boolean isRetryable(Exception exception) {
        return NOT_RETRYABLE.stream().noneMatch(type -> causeOfType(exception, type) != null);
    }

    private static <T extends Throwable> @Nullable T causeOfType(Throwable exception, Class<T> type) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return type.cast(cause);
            }
        }
        return null;
    }
}

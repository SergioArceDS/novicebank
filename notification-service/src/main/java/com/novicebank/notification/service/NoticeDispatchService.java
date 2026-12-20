package com.novicebank.notification.service;

import com.novicebank.notification.client.ExternalServiceException;
import com.novicebank.notification.client.KeycloakDirectory;
import com.novicebank.notification.client.SmtpMailer;
import com.novicebank.notification.notice.Notice;
import com.novicebank.notification.notice.NoticeComposer;
import com.novicebank.notification.notice.NoticeType;
import com.novicebank.notification.notice.Recipient;
import com.novicebank.notification.notice.RetryPolicy;
import com.novicebank.notification.repository.NoticeRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Service
public class NoticeDispatchService {

    public static final String FAILED_METRIC = "notifications.failed";
    static final String DISPATCH_OBSERVATION = "notice.dispatch";

    private static final Logger log = LoggerFactory.getLogger(NoticeDispatchService.class);

    private final NoticeRepository notices;
    private final KeycloakDirectory directory;
    private final SmtpMailer mailer;
    private final RetryPolicy retryPolicy;
    private final NoticesProperties properties;
    private final ObservationRegistry observations;
    private final Map<NoticeType, Counter> failedNotices;
    private final Clock clock;

    NoticeDispatchService(NoticeRepository notices, KeycloakDirectory directory, SmtpMailer mailer,
                          RetryPolicy retryPolicy, NoticesProperties properties, ObservationRegistry observations,
                          MeterRegistry meters, Clock clock) {
        this.notices = notices;
        this.directory = directory;
        this.mailer = mailer;
        this.retryPolicy = retryPolicy;
        this.properties = properties;
        this.observations = observations;
        this.failedNotices = failedNoticeCounters(meters);
        this.clock = clock;
    }

    private static Map<NoticeType, Counter> failedNoticeCounters(MeterRegistry meters) {
        Map<NoticeType, Counter> counters = new EnumMap<>(NoticeType.class);
        for (NoticeType type : NoticeType.values()) {
            counters.put(type, Counter.builder(FAILED_METRIC)
                    .description("Notices that could not be delivered before giving up")
                    .tag("type", type.name())
                    .register(meters));
        }
        return counters;
    }

    public int dispatchDue() {
        Instant now = clock.instant();
        List<Notice> claimed = notices.claimDue(now, now.plus(properties.claimLease()), properties.batchSize());
        ConcurrentBatch.forEach(claimed, notice -> "notice " + notice.id(), this::dispatch);
        return claimed.size();
    }

    private void dispatch(Notice notice) {
        Observation.createNotStarted(DISPATCH_OBSERVATION, observations)
                .contextualName("notice dispatch")
                .lowCardinalityKeyValue("notice.type", notice.type().name())
                .highCardinalityKeyValue("notice.id", notice.id().toString())
                .highCardinalityKeyValue("transfer.id", notice.transferId().toString())
                .observe(() -> deliver(notice));
    }

    private void deliver(Notice notice) {
        Recipient recipient;
        try {
            recipient = directory.find(notice.recipientId());
            if (recipient instanceof Recipient.Reachable reachable) {
                mailer.send(reachable.email(), NoticeComposer.compose(notice));
            }
        } catch (ExternalServiceException e) {
            retryOrGiveUp(notice, e.getMessage());
            return;
        } catch (RuntimeException e) {
            retryOrGiveUp(notice, e.getClass().getSimpleName());
            return;
        }
        Instant now = clock.instant();
        switch (recipient) {
            case Recipient.Reachable ignored -> {
                if (notices.markSent(notice.id(), now)) {
                    log.info("Notice {} {} for transfer {} is now SENT after {} attempt(s)", notice.id(),
                            notice.type(), notice.transferId(), notice.attempts());
                }
            }
            case Recipient.Unreachable unreachable -> {
                if (notices.markSkipped(notice.id(), now)) {
                    log.info("Notice {} {} for transfer {} is now SKIPPED: the recipient is {}", notice.id(),
                            notice.type(), notice.transferId(), unreachable.reason());
                }
            }
        }
    }

    private void retryOrGiveUp(Notice notice, String cause) {
        Instant now = clock.instant();
        if (!now.isBefore(notice.createdAt().plus(properties.giveUpAfter()))) {
            if (notices.markFailed(notice.id(), now)) {
                failedNotices.get(notice.type()).increment();
                log.error("ALERT: notice {} {} for transfer {} is now FAILED after {} attempts in {}; last cause: {}",
                        notice.id(), notice.type(), notice.transferId(), notice.attempts(), properties.giveUpAfter(),
                        cause);
            }
            return;
        }
        Instant nextAttemptAt = retryPolicy.nextAttemptAt(now, notice.attempts());
        if (notices.reschedule(notice.id(), nextAttemptAt)) {
            log.warn("Notice {} {} for transfer {} could not be delivered (attempt {}): {}; next attempt at {}",
                    notice.id(), notice.type(), notice.transferId(), notice.attempts(), cause, nextAttemptAt);
        }
    }
}

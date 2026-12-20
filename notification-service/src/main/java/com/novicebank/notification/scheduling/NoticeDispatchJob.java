package com.novicebank.notification.scheduling;

import com.novicebank.notification.service.NoticeDispatchService;
import com.novicebank.notification.service.NoticesProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class NoticeDispatchJob {

    private static final Logger log = LoggerFactory.getLogger(NoticeDispatchJob.class);

    private final NoticeDispatchService dispatch;
    private final NoticesProperties properties;

    NoticeDispatchJob(NoticeDispatchService dispatch, NoticesProperties properties) {
        this.dispatch = dispatch;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${novicebank.notices.dispatch-interval}")
    void dispatch() {
        try {
            int claimed;
            do {
                claimed = dispatch.dispatchDue();
            } while (claimed == properties.batchSize());
        } catch (RuntimeException e) {
            log.warn("Notice dispatch failed and will be retried on the next poll", e);
        }
    }
}

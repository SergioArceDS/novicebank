package com.novicebank.notification.service;

import com.novicebank.notification.notice.NoticeDraft;
import com.novicebank.notification.notice.TransferEvent;
import com.novicebank.notification.repository.InboxRepository;
import com.novicebank.notification.repository.NoticeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class NoticeIntakeService {

    private static final Logger log = LoggerFactory.getLogger(NoticeIntakeService.class);

    private final InboxRepository inbox;
    private final NoticeRepository notices;
    private final Clock clock;

    NoticeIntakeService(InboxRepository inbox, NoticeRepository notices, Clock clock) {
        this.inbox = inbox;
        this.notices = notices;
        this.clock = clock;
    }

    @Transactional
    public void accept(TransferEvent event) {
        Instant now = clock.instant();
        UUID transferId = event.fact().transferId();
        if (!inbox.tryRecord(event.messageId(), event.messageType(), now)) {
            log.info("Discarded duplicate message {} ({}) for transfer {}", event.messageId(), event.messageType(),
                    transferId);
            return;
        }
        for (NoticeDraft draft : event.notices()) {
            notices.createPending(event, draft, now).ifPresentOrElse(
                    id -> log.info("Notice {} {} for transfer {} is now PENDING", id, draft.type(), transferId),
                    () -> log.warn("Notice {} for transfer {} already exists; message {} created no new notice",
                            draft.type(), transferId, event.messageId()));
        }
    }
}

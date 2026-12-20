package com.novicebank.notification.service;

import com.novicebank.notification.repository.InboxRepository;
import com.novicebank.notification.repository.NoticeRepository;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;

@Service
public class RetentionService {

    private final NoticeRepository notices;
    private final InboxRepository inbox;
    private final RetentionProperties properties;
    private final Clock clock;

    RetentionService(NoticeRepository notices, InboxRepository inbox, RetentionProperties properties, Clock clock) {
        this.notices = notices;
        this.inbox = inbox;
        this.properties = properties;
        this.clock = clock;
    }

    public Purged purge() {
        Instant now = clock.instant();
        int finishedNotices = notices.deleteFinishedBefore(now.minus(properties.finishedNotices()));
        int inboxMessages = inbox.deleteReceivedBefore(now.minus(properties.inboxMessages()));
        return new Purged(finishedNotices, inboxMessages);
    }

    public record Purged(int finishedNotices, int inboxMessages) {

        public boolean any() {
            return finishedNotices + inboxMessages > 0;
        }
    }
}

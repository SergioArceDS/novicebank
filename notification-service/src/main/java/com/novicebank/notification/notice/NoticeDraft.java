package com.novicebank.notification.notice;

import java.util.Objects;

public record NoticeDraft(NoticeType type, String recipientId) {

    public NoticeDraft {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(recipientId, "recipientId");
    }
}

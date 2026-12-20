package com.novicebank.notification.notice;

import java.util.Objects;

public record NoticeMessage(String subject, String body) {

    public NoticeMessage {
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(body, "body");
    }
}

package com.novicebank.notification.client;

import com.novicebank.notification.notice.NoticeMessage;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

@Component
public class SmtpMailer {

    private final JavaMailSender sender;
    private final SenderProperties properties;

    SmtpMailer(JavaMailSender sender, SenderProperties properties) {
        this.sender = sender;
        this.properties = properties;
    }

    public void send(String to, NoticeMessage message) {
        SimpleMailMessage mail = new SimpleMailMessage();
        mail.setFrom(properties.from());
        mail.setTo(to);
        mail.setSubject(message.subject());
        mail.setText(message.body());
        try {
            sender.send(mail);
        } catch (MailException e) {
            throw new ExternalServiceException("The mail server did not accept the message ("
                    + e.getClass().getSimpleName() + ")");
        }
    }
}

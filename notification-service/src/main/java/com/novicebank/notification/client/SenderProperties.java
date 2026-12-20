package com.novicebank.notification.client;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("novicebank.mail")
public record SenderProperties(@NotBlank String from) {
}

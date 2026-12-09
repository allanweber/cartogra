package io.cartogra.contract.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Controls whether webhook rules may target loopback destinations, and the base URL of the contract links. */
@Validated
@ConfigurationProperties(prefix = "contract.notifications")
public record NotificationWebhookProperties(boolean allowLocalWebhooks, @NotBlank String baseUrl) {

    public NotificationWebhookProperties {
        if (baseUrl != null && baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
    }
}

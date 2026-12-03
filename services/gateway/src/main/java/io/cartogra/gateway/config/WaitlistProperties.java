package io.cartogra.gateway.config;

import jakarta.validation.constraints.Positive;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** The waitlist on the landing page. It is off when {@code notifyTo} is unset. Each join sends one email to it. */
@ConfigurationProperties(prefix = "app.waitlist")
@Validated
public record WaitlistProperties(
    @Nullable String notifyTo,
    @DefaultValue("3") @Positive int joinsPerMinutePerIp,
    @DefaultValue("60") @Positive int joinsPerMinuteTotal
) {

    public boolean enabled() {
        return notifyTo != null && !notifyTo.isBlank();
    }
}

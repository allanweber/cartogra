package io.cartogra.gateway.domain;

import io.cartogra.gateway.config.WaitlistProperties;
import io.cartogra.gateway.domain.exception.NotFoundException;
import io.cartogra.gateway.infrastructure.email.EmailSender;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Service;

import java.util.Locale;

@Service
public class WaitlistService {

    /** Waitlist joins, tagged {@code outcome=sent|rate_limited}. */
    public static final String JOINS_METRIC = "cartogra.waitlist.joins";

    private final WaitlistProperties props;
    private final EmailSender emailSender;
    private final Counter sent;

    public WaitlistService(WaitlistProperties props, EmailSender emailSender, MeterRegistry meterRegistry) {
        this.props = props;
        this.emailSender = emailSender;
        this.sent = meterRegistry.counter(JOINS_METRIC, "outcome", "sent");
    }

    public boolean enabled() {
        return props.enabled();
    }

    public void join(String email) {
        if (!props.enabled()) {
            throw new NotFoundException("The waitlist is not available on this instance");
        }
        emailSender.sendWaitlistJoin(props.notifyTo(), email.trim().toLowerCase(Locale.ROOT));
        sent.increment();
    }
}

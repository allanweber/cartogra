package io.cartogra.gateway.domain;

import io.cartogra.gateway.config.WaitlistProperties;
import io.cartogra.gateway.domain.exception.NotFoundException;
import io.cartogra.gateway.infrastructure.email.EmailSender;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class WaitlistServiceTest {

    @Mock
    private EmailSender emailSender;

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    @Test
    void isOffWithoutANotifyAddress() {
        var service = new WaitlistService(new WaitlistProperties(" ", 3, 60), emailSender, meters);

        assertThat(service.enabled()).isFalse();
        assertThatThrownBy(() -> service.join("ana@example.com")).isInstanceOf(NotFoundException.class);
        verifyNoInteractions(emailSender);
    }

    @Test
    void sendsOneEmailToTheNotifyAddress() {
        var service = new WaitlistService(new WaitlistProperties("owner@example.org", 3, 60), emailSender, meters);

        service.join("  Ana@Example.com ");

        verify(emailSender).sendWaitlistJoin("owner@example.org", "ana@example.com");
        assertThat(meters.counter(WaitlistService.JOINS_METRIC, "outcome", "sent").count()).isEqualTo(1);
    }
}

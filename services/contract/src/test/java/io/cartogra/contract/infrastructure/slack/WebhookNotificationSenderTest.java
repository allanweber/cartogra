package io.cartogra.contract.infrastructure.slack;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import io.cartogra.contract.config.NotificationWebhookProperties;
import io.cartogra.contract.domain.DeliveryAttempt;
import io.cartogra.contract.repository.DeliveryAttemptRepository;
import io.cartogra.web.client.TraceparentRequestInterceptor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class WebhookNotificationSenderTest {

    private static final WireMockServer WIRE_MOCK =
            new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());

    @BeforeAll
    static void startWireMock() {
        WIRE_MOCK.start();
    }

    @AfterAll
    static void stopWireMock() {
        WIRE_MOCK.stop();
    }

    @AfterEach
    void resetWireMock() {
        WIRE_MOCK.resetAll();
    }

    @Test
    void blockedLocalWebhookWritesOneFailureBeforeRetryWait() {
        UUID tenant = UUID.randomUUID();
        UUID rule = UUID.randomUUID();
        DeliveryAttemptRepository repository = mock(DeliveryAttemptRepository.class);
        WebhookNotificationSender sender = new WebhookNotificationSender(repository,
                new TraceparentRequestInterceptor(), resolver(false));
        String url = "http://localhost:" + WIRE_MOCK.port() + "/hook";

        List<DeliveryAttempt> rows = sender.send(tenant, rule, null, DeliveryAttempt.SLACK, url, "test text");

        assertThat(rows).hasSize(1);
        DeliveryAttempt row = rows.get(0);
        assertThat(row.errorCode()).isEqualTo("BLOCKED_DESTINATION");
        assertThat(row.outcome()).isEqualTo(DeliveryAttempt.FAILED);
        assertThat(row.statusCode()).isNull();
        verify(repository).insertPending(any(DeliveryAttempt.class));
        verify(repository).finish(eq(tenant), eq(row.id()), isNull(), eq("BLOCKED_DESTINATION"),
                eq(DeliveryAttempt.FAILED), any(Instant.class));
        assertThat(WIRE_MOCK.findAll(postRequestedFor(urlPathEqualTo("/hook")))).isEmpty();
    }

    @Test
    void privateAddressWritesOneBlockedRowWithNoWait() {
        UUID tenant = UUID.randomUUID();
        DeliveryAttemptRepository repository = mock(DeliveryAttemptRepository.class);
        WebhookNotificationSender sender = new WebhookNotificationSender(repository,
                new TraceparentRequestInterceptor(), resolver(false));

        List<DeliveryAttempt> rows = sender.send(tenant, UUID.randomUUID(), null, DeliveryAttempt.SLACK,
                "http://10.0.0.1/hook", "test text");

        assertThat(rows).hasSize(1);
        DeliveryAttempt row = rows.get(0);
        assertThat(row.outcome()).isEqualTo(DeliveryAttempt.FAILED);
        assertThat(row.errorCode()).isEqualTo("BLOCKED_DESTINATION");
        assertThat(row.waitMs()).isZero();
        verify(repository, times(1)).insertPending(any(DeliveryAttempt.class));
    }

    @Test
    void unexpectedRuntimeErrorWritesOneInternalErrorRowAndStops() {
        UUID tenant = UUID.randomUUID();
        DeliveryAttemptRepository repository = mock(DeliveryAttemptRepository.class);
        TraceparentRequestInterceptor failing = new TraceparentRequestInterceptor() {
            @Override
            public ClientHttpResponse intercept(HttpRequest request, byte[] body,
                                                ClientHttpRequestExecution execution) {
                throw new IllegalStateException("boom");
            }
        };
        WebhookNotificationSender sender = new WebhookNotificationSender(repository, failing,
                resolver(true));
        String url = "http://localhost:" + WIRE_MOCK.port() + "/hook";

        List<DeliveryAttempt> rows = sender.send(tenant, UUID.randomUUID(), null, DeliveryAttempt.SLACK, url,
                "test text");

        assertThat(rows).hasSize(1);
        DeliveryAttempt row = rows.get(0);
        assertThat(row.outcome()).isEqualTo(DeliveryAttempt.FAILED);
        assertThat(row.errorCode()).isEqualTo("INTERNAL_ERROR");
        verify(repository, times(1)).insertPending(any(DeliveryAttempt.class));
        verify(repository).finish(eq(tenant), eq(row.id()), isNull(), eq("INTERNAL_ERROR"),
                eq(DeliveryAttempt.FAILED), any(Instant.class));
    }

    @Test
    void allowedLocalWebhookWritesOneSentRow() {
        UUID tenant = UUID.randomUUID();
        UUID rule = UUID.randomUUID();
        DeliveryAttemptRepository repository = mock(DeliveryAttemptRepository.class);
        WebhookNotificationSender sender = new WebhookNotificationSender(repository,
                new TraceparentRequestInterceptor(), resolver(true));
        String url = "http://localhost:" + WIRE_MOCK.port() + "/hook";
        WIRE_MOCK.stubFor(post(urlPathEqualTo("/hook")).willReturn(aResponse().withStatus(200)));

        List<DeliveryAttempt> rows = sender.send(tenant, rule, null, DeliveryAttempt.SLACK, url, "test text");

        assertThat(rows).hasSize(1);
        DeliveryAttempt row = rows.get(0);
        assertThat(row.statusCode()).isEqualTo(200);
        assertThat(row.outcome()).isEqualTo(DeliveryAttempt.SENT);
        assertThat(row.errorCode()).isNull();
        verify(repository).insertPending(any(DeliveryAttempt.class));
        verify(repository).finish(eq(tenant), eq(row.id()), eq(200), isNull(),
                eq(DeliveryAttempt.SENT), any(Instant.class));
        assertThat(WIRE_MOCK.findAll(postRequestedFor(urlPathEqualTo("/hook")))).hasSize(1);
    }

    private static PinnedDnsResolver resolver(boolean allowLocal) {
        return new PinnedDnsResolver(new NotificationWebhookProperties(allowLocal, "https://example.test"));
    }

    private static InetAddress ip(String literal) {
        try {
            return InetAddress.getByName(literal);
        } catch (UnknownHostException e) {
            throw new IllegalStateException(e);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.1.2.3", "100.64.0.1", "100.127.255.254", "192.0.0.8", "198.18.0.1",
            "198.19.255.254", "240.0.0.1", "255.255.255.255", "64:ff9b::a00:1", "64:ff9b:1::1", "2002:a00:1::1",
            "::ffff:10.0.0.1", "fd00::1", "169.254.169.254", "127.0.0.1", "10.1.1.1"})
    void blocklistRefusesAddress(String literal) {
        assertThat(PinnedDnsResolver.isBlocked(ip(literal))).as(literal).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"100.63.255.255", "100.128.0.1", "198.17.255.255", "198.20.0.1", "8.8.8.8",
            "2606:4700::1111"})
    void blocklistPassesAddress(String literal) {
        assertThat(PinnedDnsResolver.isBlocked(ip(literal))).as(literal).isFalse();
    }

    @Test
    void ipv4MappedIpv6AddressIsAnIpv4Address() {
        assertThat(ip("::ffff:10.0.0.1")).isInstanceOf(Inet4Address.class);
    }

    @Test
    void resolverResolvesOnceAndReturnsTheCheckedAddress() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        PinnedDnsResolver resolver = new PinnedDnsResolver(
                new NotificationWebhookProperties(false, "https://example.test"),
                host -> new InetAddress[] {calls.getAndIncrement() == 0 ? ip("93.184.216.34") : ip("10.0.0.5")});

        InetAddress[] addresses = resolver.resolve("hooks.example.test");

        assertThat(addresses).containsExactly(ip("93.184.216.34"));
        assertThat(calls).hasValue(1);
    }

    @Test
    void resolverThrowsWhenOneAddressIsBlocked() {
        PinnedDnsResolver resolver = new PinnedDnsResolver(
                new NotificationWebhookProperties(false, "https://example.test"),
                host -> new InetAddress[] {ip("93.184.216.34"), ip("100.64.1.1")});

        assertThatThrownBy(() -> resolver.resolve("hooks.example.test"))
                .isInstanceOf(BlockedDestinationException.class);
    }

    @Test
    void blockedResolutionWritesOneBlockedRowAndOpensNoConnection() {
        DeliveryAttemptRepository repository = mock(DeliveryAttemptRepository.class);
        PinnedDnsResolver blocked = new PinnedDnsResolver(
                new NotificationWebhookProperties(false, "https://example.test"),
                host -> new InetAddress[] {ip("100.64.1.1")});
        WebhookNotificationSender sender = new WebhookNotificationSender(repository,
                new TraceparentRequestInterceptor(), blocked);

        List<DeliveryAttempt> rows = sender.send(UUID.randomUUID(), UUID.randomUUID(), null,
                DeliveryAttempt.SLACK, "http://hooks.example.test:" + WIRE_MOCK.port() + "/hook", "text");

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).errorCode()).isEqualTo("BLOCKED_DESTINATION");
        assertThat(WIRE_MOCK.findAll(postRequestedFor(urlPathEqualTo("/hook")))).isEmpty();
    }

    @Test
    void localHostResolvesToLoopbackOnlyWhenAllowed() {
        assertThat(resolver(true).resolve("localhost")).allMatch(InetAddress::isLoopbackAddress);
        assertThatThrownBy(() -> resolver(false).resolve("localhost"))
                .isInstanceOf(BlockedDestinationException.class);
    }
}

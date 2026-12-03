package io.cartogra.topology.infrastructure.registry;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import io.cartogra.topology.config.RegistryClientProperties;
import io.cartogra.web.client.TraceparentRequestInterceptor;
import io.cartogra.web.security.InternalTokens;
import io.cartogra.web.tracing.SpanCapture;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.SpanKind;
import org.springframework.web.client.RestClient;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.assertj.core.api.Assertions.assertThat;
import java.time.Clock;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RegistryMembershipClientTest {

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

    private RegistryMembershipClient client() {
        return client(RestClient.builder());
    }

    private RegistryMembershipClient client(RestClient.Builder builder) {
        return new RegistryMembershipClient(
                new RegistryClientProperties("http://localhost:" + WIRE_MOCK.port(), Duration.ofSeconds(3)),
                builder,
                new TraceparentRequestInterceptor(),
                InternalTokens.codec(Clock.systemUTC()));
    }

    @Test
    void emitsClientSpan() {
        WIRE_MOCK.stubFor(post(urlPathEqualTo("/internal/services/access")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody("{\"data\":{}}")));
        try (var capture = new SpanCapture()) {
            var builder = RestClient.builder().observationRegistry(capture.registry());
            var parent = capture.startSpan("parent");
            try (var _ = parent.makeCurrent()) {
                client(builder).checkAccess(UUID.randomUUID(), UUID.randomUUID(), List.of(UUID.randomUUID()));
            } finally {
                parent.end();
            }

            var clientSpans = capture.finishedSpans().stream()
                    .filter(span -> span.getKind() == SpanKind.CLIENT).toList();
            assertThat(clientSpans).hasSize(1);
            assertThat(clientSpans.getFirst().getTraceId()).isEqualTo(parent.getSpanContext().getTraceId());
            assertThat(clientSpans.getFirst().getAttributes().get(AttributeKey.stringKey("server.address")))
                    .isEqualTo("localhost");
        }
    }

    @Test
    void returnsMapFromRegistryResponse() {
        UUID tenantId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();

        WIRE_MOCK.stubFor(post(urlPathEqualTo("/internal/services/access"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"data":{"%s":true},"traceId":"a3f1c8d2000000000000000000000000"}
                                """.formatted(serviceId))));

        Map<UUID, Boolean> result = client().checkAccess(tenantId, userId, List.of(serviceId));

        assertThat(result).containsEntry(serviceId, true);
        WIRE_MOCK.verify(postRequestedFor(urlPathEqualTo("/internal/services/access"))
                .withHeader("X-Tenant-Id", equalTo(tenantId.toString()))
                .withHeader(InternalTokens.HEADER, matching("[^.]+\\.[^.]+\\.[^.]+")));
    }

    @Test
    void retriesUpTo3TimesOnTransientFailure_thenSucceeds() {
        UUID tenantId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();

        WIRE_MOCK.stubFor(post(urlPathEqualTo("/internal/services/access"))
                .inScenario("retry")
                .whenScenarioStateIs(STARTED)
                .willReturn(aResponse().withStatus(500))
                .willSetStateTo("second"));
        WIRE_MOCK.stubFor(post(urlPathEqualTo("/internal/services/access"))
                .inScenario("retry")
                .whenScenarioStateIs("second")
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"data":{"%s":false},"traceId":"a3f1c8d2000000000000000000000000"}
                                """.formatted(serviceId))));

        Map<UUID, Boolean> result = client().checkAccess(tenantId, userId, List.of(serviceId));

        assertThat(result).containsEntry(serviceId, false);
        WIRE_MOCK.verify(2, postRequestedFor(urlPathEqualTo("/internal/services/access")));
    }

    @Test
    void exhaustsRetries_thenPropagatesRestClientException() {
        UUID tenantId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();

        WIRE_MOCK.stubFor(post(urlPathEqualTo("/internal/services/access"))
                .willReturn(aResponse().withStatus(500)));

        assertThatThrownBy(() -> client().checkAccess(tenantId, userId, List.of(serviceId)))
                .isInstanceOf(RestClientException.class);

        WIRE_MOCK.verify(3, postRequestedFor(urlPathEqualTo("/internal/services/access")));
    }
}

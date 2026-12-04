package io.cartogra.registry.config;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import io.cartogra.web.tracing.SpanCapture;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.SpanKind;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

class HttpClientConfigTest {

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

    @Test
    void emitsClientSpan() {
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/health")).willReturn(aResponse().withStatus(200)));
        try (var capture = new SpanCapture()) {
            var builder = RestClient.builder().observationRegistry(capture.registry());
            var client = new HttpClientConfig().healthProbeRestClient(builder, Duration.ofSeconds(3));
            var parent = capture.startSpan("parent");
            try (var _ = parent.makeCurrent()) {
                client.get().uri("http://localhost:" + WIRE_MOCK.port() + "/health").retrieve().toBodilessEntity();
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
}

package io.cartogra.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.SpanProcessor;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;

/** The rate limiter makes a Valkey span only inside a sampled request. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "management.tracing.sampling.probability=1.0")
@Import(RedisSpanIT.SpanCaptureConfig.class)
class RedisSpanIT extends AbstractGatewayIT {

    private static final AttributeKey<String> DB_SYSTEM = AttributeKey.stringKey("db.system");
    private static final AttributeKey<String> SERVER_ADDRESS = AttributeKey.stringKey("server.address");

    @LocalServerPort
    private int port;

    @Autowired
    private SpanCaptureConfig.Spans spans;

    @Autowired
    private StringRedisTemplate redis;

    @BeforeEach
    void clearSpans() {
        spans.list().clear();
    }

    @Test
    void rateLimitCheckMakesRedisClientSpanWithServerAddress() throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient().send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auth/login")).GET().build(),
            HttpResponse.BodyHandlers.ofString());

        assertThat(response.headers().firstValue("X-Trace-Id")).isPresent();
        List<SpanData> redisSpans = redisSpans();
        assertThat(redisSpans).isNotEmpty();
        SpanData span = redisSpans.getFirst();
        assertThat(span.getKind()).isEqualTo(SpanKind.CLIENT);
        assertThat(span.getAttributes().get(DB_SYSTEM)).isEqualTo("redis");
        assertThat(span.getAttributes().get(SERVER_ADDRESS)).isEqualTo(REDIS.getHost());
        assertThat(span.getParentSpanContext().isValid()).isTrue();
    }

    @Test
    void commandOutsideAnyRequestMakesNoSpan() {
        redis.keys("rate_limit:*");

        assertThat(spans.list()).isEmpty();
    }

    private List<SpanData> redisSpans() {
        return spans.list().stream()
            .filter(s -> "redis".equals(s.getAttributes().get(DB_SYSTEM)))
            .toList();
    }

    @TestConfiguration
    static class SpanCaptureConfig {

        record Spans(List<SpanData> list) {
        }

        @Bean
        Spans spans() {
            return new Spans(new CopyOnWriteArrayList<>());
        }

        @Bean
        SpanProcessor capturingSpanProcessor(Spans spans) {
            return SimpleSpanProcessor.create(new SpanExporter() {
                @Override
                public CompletableResultCode export(Collection<SpanData> batch) {
                    spans.list().addAll(batch);
                    return CompletableResultCode.ofSuccess();
                }

                @Override
                public CompletableResultCode flush() {
                    return CompletableResultCode.ofSuccess();
                }

                @Override
                public CompletableResultCode shutdown() {
                    return CompletableResultCode.ofSuccess();
                }
            });
        }
    }
}

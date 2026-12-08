package io.cartogra.registry;

import io.cartogra.test.KafkaTestSupport;
import io.cartogra.test.PostgresTestSupport;
import io.cartogra.web.security.InternalTokens;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.SpanProcessor;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/** A statement makes a CLIENT span with the database attributes only inside a sampled request. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "management.tracing.sampling.probability=1.0")
@Import(JdbcSpanIT.SpanCaptureConfig.class)
class JdbcSpanIT {

    private static final AttributeKey<String> DB_SYSTEM = AttributeKey.stringKey("db.system");
    private static final AttributeKey<String> SERVER_ADDRESS = AttributeKey.stringKey("server.address");
    private static final AttributeKey<String> DB_STATEMENT = AttributeKey.stringKey("db.statement");
    private static final AttributeKey<String> DB_NAMESPACE = AttributeKey.stringKey("db.namespace");

    @LocalServerPort
    private int port;

    @Autowired
    private SpanCaptureConfig.Spans spans;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> PostgresTestSupport.POSTGRES.getJdbcUrl() + "&currentSchema=registry");
        registry.add("spring.datasource.username", () -> PostgresTestSupport.APP_USER);
        registry.add("spring.datasource.password", () -> PostgresTestSupport.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> PostgresTestSupport.OWNER_USER);
        registry.add("spring.flyway.password", () -> PostgresTestSupport.OWNER_PASSWORD);
        registry.add("spring.kafka.bootstrap-servers", KafkaTestSupport.KAFKA::getBootstrapServers);
    }

    @Test
    void requestMakesJdbcClientSpanAndNeitherFlywayNorABareStatementDoes() throws Exception {
        assertThat(statements("flyway_schema_history")).as("Flyway at start").isEmpty();
        jdbcTemplate.queryForObject("SELECT 12345", Integer.class);
        assertThat(statements("SELECT ?")).as("statement outside a request").isEmpty();
        assertThat(statements("pg_try_advisory_lock")).as("scheduled statement").isEmpty();
        assertThat(statements("health_endpoint")).as("scheduled statement").isEmpty();

        UUID tenantId = UUID.randomUUID();
        String path = "/api/v1/registry/internal/services/by-external-id?tenantId=" + tenantId
                + "&externalId=" + URLEncoder.encode("halcyon/none", StandardCharsets.UTF_8);
        HttpResponse<String> response = HttpClient.newHttpClient().send(HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .header("X-Tenant-Id", tenantId.toString())
                .header(InternalTokens.HEADER, InternalTokens.service("registry", tenantId))
                .GET().build(), HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(404);
        List<SpanData> found = statements("services");
        assertThat(found).isNotEmpty();
        SpanData span = found.getFirst();
        assertThat(span.getKind()).isEqualTo(SpanKind.CLIENT);
        assertThat(span.getAttributes().get(DB_SYSTEM)).isEqualTo("postgresql");
        assertThat(span.getAttributes().get(SERVER_ADDRESS)).isEqualTo(PostgresTestSupport.POSTGRES.getHost());
        assertThat(span.getAttributes().get(DB_NAMESPACE)).isEqualTo(PostgresTestSupport.POSTGRES.getDatabaseName());
        assertThat(span.getParentSpanContext().isValid()).isTrue();
    }

    private List<SpanData> statements(String text) {
        return databaseSpans().stream()
                .filter(s -> String.valueOf(s.getAttributes().get(DB_STATEMENT)).contains(text)).toList();
    }

    private List<SpanData> databaseSpans() {
        return spans.list().stream().filter(s -> s.getAttributes().get(DB_SYSTEM) != null).toList();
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

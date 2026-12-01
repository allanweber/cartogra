package io.cartogra.gateway.infrastructure.kafka;

import io.cartogra.gateway.config.OtlpIntakeProperties;
import io.cartogra.gateway.domain.IntakeBatch;
import io.cartogra.gateway.domain.SanitizedBatch;
import io.cartogra.gateway.domain.exception.OtlpIntakeException;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OtlpSpanRecordWriterTest {

    private static final UUID TENANT = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String TRACE = "5b8efff798038103d269b633813fc60c";

    private final JsonMapper json = JsonMapper.builder().build();
    private final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);

    @SuppressWarnings("unchecked")
    private OtlpSpanRecordWriter writer(int recordMaxBytes, Duration timeout) {
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
        return new OtlpSpanRecordWriter(kafka,
                new OtlpIntakeProperties(4_194_304, 8_388_608, 5000, 4, timeout, recordMaxBytes,
                        250_000, 2, Duration.ofSeconds(10)));
    }

    private static IntakeBatch.Attribute string(String key, String value) {
        return new IntakeBatch.Attribute(key, IntakeBatch.Value.ofString(value));
    }

    private static SanitizedBatch fixture() {
        var client = new SanitizedBatch.Span(TRACE, "eee19b7ec3c1b174", "eee19b7ec3c1b173", 3,
                List.of(string("peer.service", "payments"), string("http.request.method", "GET")));
        var producer = new SanitizedBatch.Span("5b8efff798038103d269b633813fc60d", "eee19b7ec3c1b175", "", 4,
                List.of(string("messaging.system", "kafka"), string("messaging.destination.name", "payments.events"),
                        new IntakeBatch.Attribute("messaging.destination.temporary", IntakeBatch.Value.ofBool(false))));
        return new SanitizedBatch(TENANT, List.of(new SanitizedBatch.Resource("ledger", List.of(client, producer))));
    }

    private List<ProducerRecord<String, String>> sent(int times) {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka, times(times)).send(captor.capture());
        return captor.getAllValues();
    }

    @Test
    void recordOfTheFixtureEqualsTheGoldenFile() throws IOException {
        writer(524_288, Duration.ofSeconds(10)).write(fixture());

        var records = sent(1);
        assertThat(records.getFirst().topic()).isEqualTo("cartogra.observability.spans");
        assertThat(records.getFirst().key()).isEqualTo(TENANT.toString());
        try (InputStream golden = getClass().getResourceAsStream("/otlp/gateway-span-record.json")) {
            JsonNode expected = json.readTree(new String(golden.readAllBytes(), StandardCharsets.UTF_8));
            assertThat(json.readTree(records.getFirst().value())).isEqualTo(expected);
        }
    }

    @Test
    void largeBatchSplitsIntoRecordsBelowTheLimit() {
        List<SanitizedBatch.Span> spans = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            spans.add(new SanitizedBatch.Span(TRACE, "%016x".formatted(i + 1), "", 3,
                    List.of(string("peer.service", "payments-" + i))));
        }
        var batch = new SanitizedBatch(TENANT, List.of(
                new SanitizedBatch.Resource("ledger", spans), new SanitizedBatch.Resource("billing", spans)));

        writer(4000, Duration.ofSeconds(10)).write(batch);

        var records = sent(sentCount());
        assertThat(records.size()).isGreaterThan(1);
        int total = 0;
        for (var record : records) {
            assertThat(record.value().getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(4000);
            assertThat(record.key()).isEqualTo(TENANT.toString());
            JsonNode root = json.readTree(record.value());
            for (JsonNode resource : root.get("resourceSpans")) {
                assertThat(resource.at("/resource/attributes/1/value/stringValue").asString())
                        .isEqualTo(TENANT.toString());
                total += resource.at("/scopeSpans/0/spans").size();
            }
        }
        assertThat(total).isEqualTo(400);
    }

    private int sentCount() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka, org.mockito.Mockito.atLeastOnce()).send(captor.capture());
        return captor.getAllValues().size();
    }

    @Test
    void emptyBatchWritesNoRecord() {
        writer(524_288, Duration.ofSeconds(10)).write(new SanitizedBatch(TENANT, List.of()));

        verify(kafka, never()).send(any(ProducerRecord.class));
    }

    @Test
    void failedFutureGives503WithRetryAfter() {
        var writer = writer(524_288, Duration.ofSeconds(10));
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker down")));

        assertThatThrownBy(() -> writer.write(fixture()))
                .isInstanceOfSatisfying(OtlpIntakeException.class, e -> {
                    assertThat(e.status()).isEqualTo(503);
                    assertThat(e.retryAfterSeconds()).isPositive();
                });
    }

    @Test
    void sendThatNeverCompletesGives503AfterTheTimeout() {
        var writer = writer(524_288, Duration.ofMillis(50));
        when(kafka.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());

        assertThatThrownBy(() -> writer.write(fixture()))
                .isInstanceOfSatisfying(OtlpIntakeException.class, e -> assertThat(e.status()).isEqualTo(503));
    }

    @Test
    void synchronousSendErrorGives503() {
        var writer = writer(524_288, Duration.ofSeconds(10));
        when(kafka.send(any(ProducerRecord.class))).thenThrow(new IllegalStateException("block timeout"));

        assertThatThrownBy(() -> writer.write(fixture()))
                .isInstanceOfSatisfying(OtlpIntakeException.class, e -> assertThat(e.status()).isEqualTo(503));
    }
}

package io.cartogra.gateway.infrastructure.kafka;

import io.cartogra.gateway.config.OtlpIntakeProperties;
import io.cartogra.gateway.domain.IntakeBatch;
import io.cartogra.gateway.domain.SanitizedBatch;
import io.cartogra.gateway.domain.exception.OtlpIntakeException;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.jspecify.annotations.Nullable;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;
import tools.jackson.core.io.JsonStringEncoder;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Writes a {@link SanitizedBatch} to the spans topic as OTLP/JSON, in the shape that Topology reads. A record
 * is closed when its JSON passes {@code record-max-bytes}, and the next span starts a new record. The method
 * returns after the ack of each record. The key of each record is the tenant ID.
 */
@Component
public class OtlpSpanRecordWriter {

    public static final String TOPIC = "cartogra.observability.spans";
    static final String TENANT_ATTRIBUTE = "cartogra.tenant.id";
    static final long RETRY_AFTER_SECONDS = 5;

    private static final String RECORD_START = "{\"resourceSpans\":[";
    private static final String RECORD_END = "]}";
    private static final String RESOURCE_TAIL = "]}]}";

    private final KafkaTemplate<String, String> kafka;
    private final OtlpIntakeProperties props;

    public OtlpSpanRecordWriter(KafkaTemplate<String, String> kafka, OtlpIntakeProperties props) {
        this.kafka = kafka;
        this.props = props;
    }

    /**
     * Sends the batch and waits for all acks. An empty batch writes no record.
     *
     * @throws OtlpIntakeException 503 with Retry-After when a send fails or the send timeout passes
     */
    public void write(SanitizedBatch batch) {
        List<String> records = toRecords(batch);
        if (records.isEmpty()) {
            return;
        }
        String key = batch.tenantId().toString();
        String traceparent = currentTraceparent();
        try {
            List<CompletableFuture<SendResult<String, String>>> sends = new ArrayList<>();
            for (String value : records) {
                ProducerRecord<String, String> record = new ProducerRecord<>(TOPIC, key, value);
                if (traceparent != null) {
                    record.headers().add("traceparent", traceparent.getBytes(StandardCharsets.UTF_8));
                }
                sends.add(kafka.send(record));
            }
            CompletableFuture.allOf(sends.toArray(CompletableFuture[]::new))
                    .get(props.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable(e);
        } catch (ExecutionException | TimeoutException | RuntimeException e) {
            throw unavailable(e);
        }
    }

    private static OtlpIntakeException unavailable(Exception cause) {
        return OtlpIntakeException.unavailable("The spans could not be stored. Send the request again.",
                RETRY_AFTER_SECONDS, cause);
    }

    /** The JSON values of the records, each below {@code record-max-bytes} when one span allows it. */
    List<String> toRecords(SanitizedBatch batch) {
        List<String> records = new ArrayList<>();
        String tenantAttribute = attribute(TENANT_ATTRIBUTE, IntakeBatch.Value.ofString(batch.tenantId().toString()));
        RecordBuilder current = new RecordBuilder();
        for (SanitizedBatch.Resource resource : batch.resources()) {
            String head = "{\"resource\":{\"attributes\":["
                    + attribute("service.name", IntakeBatch.Value.ofString(resource.serviceName())) + ","
                    + tenantAttribute + "]},\"scopeSpans\":[{\"spans\":[";
            int fixed = byteLength(head) + RESOURCE_TAIL.length();
            current.closeResource();
            boolean open = false;
            for (SanitizedBatch.Span span : resource.spans()) {
                String spanJson = spanJson(span);
                int spanBytes = byteLength(spanJson);
                int cost = spanBytes + (open ? current.separatorBeforeSpan() : fixed + current.separatorBeforeResource());
                if (current.bytes + cost > props.recordMaxBytes() && current.resources > 0) {
                    records.add(current.finish());
                    current = new RecordBuilder();
                    open = false;
                }
                if (!open) {
                    current.openResource(head, fixed);
                    open = true;
                }
                current.addSpan(spanJson, spanBytes);
            }
        }
        if (current.resources > 0) {
            records.add(current.finish());
        }
        return records;
    }

    private static int byteLength(String text) {
        return text.getBytes(StandardCharsets.UTF_8).length;
    }

    /** One Kafka record while it grows. The byte count is exact for the final JSON. */
    private static final class RecordBuilder {

        private final StringBuilder json = new StringBuilder(RECORD_START);
        private int bytes = RECORD_START.length() + RECORD_END.length();
        private int resources;
        private int spansInOpenResource;
        private boolean resourceOpen;

        int separatorBeforeResource() {
            return resources > 0 ? 1 : 0;
        }

        int separatorBeforeSpan() {
            return spansInOpenResource > 0 ? 1 : 0;
        }

        void openResource(String head, int fixedBytes) {
            bytes += fixedBytes + separatorBeforeResource();
            if (resources > 0) {
                json.append(',');
            }
            json.append(head);
            resources++;
            spansInOpenResource = 0;
            resourceOpen = true;
        }

        void addSpan(String spanJson, int spanBytes) {
            bytes += spanBytes + separatorBeforeSpan();
            if (spansInOpenResource > 0) {
                json.append(',');
            }
            json.append(spanJson);
            spansInOpenResource++;
        }

        void closeResource() {
            if (resourceOpen) {
                json.append(RESOURCE_TAIL);
                resourceOpen = false;
            }
        }

        String finish() {
            closeResource();
            return json.append(RECORD_END).toString();
        }
    }

    private static String spanJson(SanitizedBatch.Span span) {
        StringBuilder json = new StringBuilder("{\"traceId\":\"").append(span.traceId())
                .append("\",\"spanId\":\"").append(span.spanId()).append('"');
        if (!span.parentSpanId().isEmpty()) {
            json.append(",\"parentSpanId\":\"").append(span.parentSpanId()).append('"');
        }
        json.append(",\"kind\":").append(span.kind()).append(",\"attributes\":[");
        boolean first = true;
        for (IntakeBatch.Attribute attribute : span.attributes()) {
            if (!first) {
                json.append(',');
            }
            json.append(attribute(attribute.key(), attribute.value()));
            first = false;
        }
        return json.append("]}").toString();
    }

    private static String attribute(String key, IntakeBatch.Value value) {
        String rendered = value.type() == IntakeBatch.Value.Type.BOOL
                ? "{\"boolValue\":" + value.flag() + "}"
                : "{\"stringValue\":\"" + escape(value.text()) + "\"}";
        return "{\"key\":\"" + escape(key) + "\",\"value\":" + rendered + "}";
    }

    private static String escape(String text) {
        StringBuilder quoted = new StringBuilder(text.length() + 8);
        JsonStringEncoder.getInstance().quoteAsString(text, quoted);
        return quoted.toString();
    }

    private static @Nullable String currentTraceparent() {
        SpanContext context = Span.current().getSpanContext();
        if (!context.isValid()) {
            return null;
        }
        return "00-%s-%s-%s".formatted(context.getTraceId(), context.getSpanId(),
                context.getTraceFlags().asHex());
    }
}

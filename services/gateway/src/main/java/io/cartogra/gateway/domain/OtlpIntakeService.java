package io.cartogra.gateway.domain;

import io.cartogra.gateway.infrastructure.kafka.OtlpSpanRecordWriter;
import org.springframework.stereotype.Service;

import java.io.InputStream;

/**
 * The trusted OTLP intake: decode the body, validate and minimise the spans, set the tenant of the key, and
 * write the records to Kafka. The key lookup is the only database query. This service has no query.
 */
@Service
public class OtlpIntakeService {

    private final OtlpRequestDecoder decoder;
    private final OtlpSpanSanitizer sanitizer;
    private final OtlpSpanRecordWriter writer;

    public OtlpIntakeService(OtlpRequestDecoder decoder, OtlpSpanSanitizer sanitizer, OtlpSpanRecordWriter writer) {
        this.decoder = decoder;
        this.sanitizer = sanitizer;
        this.writer = writer;
    }

    /** Stores the spans of the body for the tenant of the key. It returns after the Kafka ack. */
    public void accept(ApiKey key, String contentType, String contentEncoding, long contentLength,
            InputStream body) {
        IntakeBatch batch = decoder.decode(contentType, contentEncoding, contentLength, body);
        writer.write(sanitizer.sanitize(batch, key.tenantId()));
    }
}

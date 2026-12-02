package io.cartogra.gateway.domain;

import io.cartogra.gateway.config.OtlpIntakeProperties;
import io.cartogra.gateway.domain.exception.OtlpIntakeException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Checks a decoded batch and keeps only what Topology reads. The first fault gives a 400 that names it. An
 * attribute that is not on the allowlist is dropped and is not a fault. The tenant of the key replaces each
 * tenant in the body, because the body is not trusted.
 */
@Component
public class OtlpSpanSanitizer {

    static final String SERVICE_NAME = OtlpAttributeAllowlist.SERVICE_NAME;
    static final String TEMPORARY_DESTINATION = OtlpAttributeAllowlist.TEMPORARY_DESTINATION;
    static final int MAX_VALUE_LENGTH = 256;
    static final int TRACE_ID_HEX_LENGTH = 32;
    static final int SPAN_ID_HEX_LENGTH = 16;
    static final int MAX_KIND = 5;

    private final OtlpIntakeProperties props;

    public OtlpSpanSanitizer(OtlpIntakeProperties props) {
        this.props = props;
    }

    /**
     * Validates the batch and returns the minimised batch of the tenant. A resource without spans is dropped.
     *
     * @throws OtlpIntakeException 413 when the batch has too many spans, else 400 for the first fault
     */
    public SanitizedBatch sanitize(IntakeBatch batch, UUID tenantId) {
        if (batch.spanCount() > props.maxSpans()) {
            throw OtlpIntakeException.tooLarge("The request has more than %d spans".formatted(props.maxSpans()));
        }
        List<SanitizedBatch.Resource> resources = new ArrayList<>();
        int resourceIndex = 0;
        for (IntakeBatch.Resource resource : batch.resources()) {
            if (!resource.spans().isEmpty()) {
                resources.add(sanitizeResource(resource, "resourceSpans[%d]".formatted(resourceIndex)));
            }
            resourceIndex++;
        }
        return new SanitizedBatch(tenantId, resources);
    }

    private SanitizedBatch.Resource sanitizeResource(IntakeBatch.Resource resource, String where) {
        String serviceName = serviceNameOf(resource, where);
        List<SanitizedBatch.Span> spans = new ArrayList<>();
        int spanIndex = 0;
        for (IntakeBatch.Span span : resource.spans()) {
            spans.add(sanitizeSpan(span, "%s.spans[%d]".formatted(where, spanIndex)));
            spanIndex++;
        }
        return new SanitizedBatch.Resource(serviceName, spans);
    }

    private static String serviceNameOf(IntakeBatch.Resource resource, String where) {
        Optional<IntakeBatch.Attribute> attribute = resource.attributes().stream()
                .filter(a -> SERVICE_NAME.equals(a.key())).findFirst();
        String field = where + ".resource." + SERVICE_NAME;
        if (attribute.isEmpty()) {
            throw OtlpIntakeException.malformed("%s is required".formatted(field));
        }
        String value = stringValue(attribute.get(), field);
        if (value.isBlank()) {
            throw OtlpIntakeException.malformed("%s must not be blank".formatted(field));
        }
        return value;
    }

    private static SanitizedBatch.Span sanitizeSpan(IntakeBatch.Span span, String where) {
        requireId(span.traceId(), TRACE_ID_HEX_LENGTH, "traceId", where, true);
        requireId(span.spanId(), SPAN_ID_HEX_LENGTH, "spanId", where, true);
        if (!span.parentSpanId().isEmpty()) {
            requireId(span.parentSpanId(), SPAN_ID_HEX_LENGTH, "parentSpanId", where, false);
        }
        if (span.kind() < 0 || span.kind() > MAX_KIND) {
            throw OtlpIntakeException.malformed("%s.kind must be 0 to %d, not %d".formatted(where, MAX_KIND,
                    span.kind()));
        }
        List<IntakeBatch.Attribute> kept = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (IntakeBatch.Attribute attribute : span.attributes()) {
            if (!OtlpAttributeAllowlist.SPAN.contains(attribute.key())) {
                continue;
            }
            String field = where + "." + attribute.key();
            IntakeBatch.Attribute checked = TEMPORARY_DESTINATION.equals(attribute.key())
                    ? boolAttribute(attribute, field) : stringAttribute(attribute, field);
            if (seen.add(attribute.key())) {
                kept.add(checked);
            }
        }
        return new SanitizedBatch.Span(span.traceId(), span.spanId(), span.parentSpanId(), span.kind(), kept);
    }

    private static void requireId(String hex, int hexLength, String name, String where, boolean nonZero) {
        if (hex.length() != hexLength) {
            throw OtlpIntakeException.malformed("%s.%s must be %d bytes, not %d".formatted(where, name,
                    hexLength / 2, hex.length() / 2));
        }
        if (nonZero && hex.chars().allMatch(c -> c == '0')) {
            throw OtlpIntakeException.malformed("%s.%s must not be all zero".formatted(where, name));
        }
    }

    private static IntakeBatch.Attribute stringAttribute(IntakeBatch.Attribute attribute, String field) {
        stringValue(attribute, field);
        return attribute;
    }

    private static IntakeBatch.Attribute boolAttribute(IntakeBatch.Attribute attribute, String field) {
        if (attribute.value().type() != IntakeBatch.Value.Type.BOOL) {
            throw OtlpIntakeException.malformed("%s must be a bool".formatted(field));
        }
        return attribute;
    }

    private static String stringValue(IntakeBatch.Attribute attribute, String field) {
        if (attribute.value().type() != IntakeBatch.Value.Type.STRING) {
            throw OtlpIntakeException.malformed("%s must be a string".formatted(field));
        }
        String text = attribute.value().text();
        if (text.length() > MAX_VALUE_LENGTH) {
            throw OtlpIntakeException.malformed("%s is longer than %d characters".formatted(field,
                    MAX_VALUE_LENGTH));
        }
        if (text.codePoints().anyMatch(Character::isISOControl)) {
            throw OtlpIntakeException.malformed("%s has a control character".formatted(field));
        }
        return text;
    }
}

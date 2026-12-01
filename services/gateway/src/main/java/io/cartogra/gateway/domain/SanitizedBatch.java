package io.cartogra.gateway.domain;

import java.util.List;
import java.util.UUID;

/**
 * A validated and minimised batch of spans for one tenant. It has only the data that Topology reads: the
 * service name of each resource, and the allowlisted attributes of each span.
 */
public record SanitizedBatch(UUID tenantId, List<Resource> resources) {

    public SanitizedBatch {
        resources = List.copyOf(resources);
    }

    public boolean isEmpty() {
        return resources.isEmpty();
    }

    public record Resource(String serviceName, List<Span> spans) {

        public Resource {
            spans = List.copyOf(spans);
        }
    }

    /** {@code parentSpanId} is empty for a root span. */
    public record Span(String traceId, String spanId, String parentSpanId, int kind,
            List<IntakeBatch.Attribute> attributes) {

        public Span {
            attributes = List.copyOf(attributes);
        }
    }
}

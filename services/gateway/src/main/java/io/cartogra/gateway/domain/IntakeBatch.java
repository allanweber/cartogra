package io.cartogra.gateway.domain;

import java.util.List;

/**
 * The decoded OTLP trace request, the same for protobuf and for JSON. It keeps the resources that have spans,
 * with the allowlisted attributes, and the spans with the data that the sanitizer checks. The IDs are lower-case hex. The span name,
 * the times, the status, the events, the links, and the scope are not kept.
 */
public record IntakeBatch(List<Resource> resources) {

    public IntakeBatch {
        resources = List.copyOf(resources);
    }

    /** The number of spans in all resources. */
    public int spanCount() {
        return resources.stream().mapToInt(r -> r.spans().size()).sum();
    }

    /** A resource with the spans of all its scopes. */
    public record Resource(List<Attribute> attributes, List<Span> spans) {

        public Resource {
            attributes = List.copyOf(attributes);
            spans = List.copyOf(spans);
        }
    }

    /** A span. {@code parentSpanId} is empty for a root span. */
    public record Span(String traceId, String spanId, String parentSpanId, int kind, List<Attribute> attributes) {

        public Span {
            attributes = List.copyOf(attributes);
        }
    }

    public record Attribute(String key, Value value) {
    }

    /** The value of an attribute. Only the string and the bool types matter; each other type is {@code OTHER}. */
    public record Value(Type type, String text, boolean flag) {

        public enum Type { STRING, BOOL, OTHER }

        public static Value ofString(String text) {
            return new Value(Type.STRING, text, false);
        }

        public static Value ofBool(boolean flag) {
            return new Value(Type.BOOL, "", flag);
        }

        public static Value other() {
            return new Value(Type.OTHER, "", false);
        }
    }
}

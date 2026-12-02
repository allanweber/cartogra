package io.cartogra.gateway.domain;

import com.google.protobuf.CodedInputStream;
import io.cartogra.gateway.config.OtlpIntakeProperties;
import io.cartogra.gateway.domain.exception.OtlpIntakeException;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.zip.GZIPInputStream;

/**
 * Reads the body of an OTLP/HTTP trace request, in protobuf or in JSON, with or without gzip. The read has
 * hard limits, so a large or hostile body cannot use the memory of the gateway: the stream stops at the body
 * limit and at the read deadline, the gzip output stops at the decoded limit, and the parse stops at the span
 * and the attribute limits. Nothing is buffered as one array. The parse keeps only the data that
 * {@link OtlpSpanSanitizer} needs: the attributes of {@link OtlpAttributeAllowlist} (the first of each key) and
 * the resources that have spans.
 */
@Component
public class OtlpRequestDecoder {

    static final String PROTOBUF = "application/x-protobuf";
    static final String JSON = "application/json";

    private static final int JSON_MAX_NESTING = 64;

    private static final int FIELD_RESOURCE_SPANS = 1;
    private static final int FIELD_RESOURCE = 1;
    private static final int FIELD_SCOPE_SPANS = 2;
    private static final int FIELD_SCOPE_SPAN_LIST = 2;
    private static final int FIELD_TRACE_ID = 1;
    private static final int FIELD_SPAN_ID = 2;
    private static final int FIELD_PARENT_SPAN_ID = 4;
    private static final int FIELD_KIND = 6;
    private static final int FIELD_SPAN_ATTRIBUTES = 9;
    private static final int FIELD_RESOURCE_ATTRIBUTES = 1;
    private static final int FIELD_KEY = 1;
    private static final int FIELD_VALUE = 2;
    private static final int FIELD_STRING_VALUE = 1;
    private static final int FIELD_BOOL_VALUE = 2;
    private static final int WIRE_VARINT = 0;
    private static final int WIRE_LEN = 2;

    private static final Set<String> ANY_VALUE_FIELDS = Set.of(
            "stringValue", "boolValue", "intValue", "doubleValue", "arrayValue", "kvlistValue", "bytesValue");

    private final OtlpIntakeProperties props;
    private final ObjectMapper json;

    public OtlpRequestDecoder(OtlpIntakeProperties props) {
        this.props = props;
        StreamReadConstraints constraints = StreamReadConstraints.builder()
                .maxNestingDepth(JSON_MAX_NESTING)
                .maxStringLength(props.maxDecodedBytes())
                .build();
        this.json = JsonMapper.builder(JsonFactory.builder().streamReadConstraints(constraints).build()).build();
    }

    /**
     * Decodes the body. The read stops at the limits of {@link OtlpIntakeProperties}.
     *
     * @param contentType the {@code Content-Type} header, may be null
     * @param contentEncoding the {@code Content-Encoding} header, may be null
     * @param contentLength the {@code Content-Length} header, or -1 when it is not known
     * @param body the raw body
     * @throws OtlpIntakeException 415 for a media type or encoding that is not supported, 413 for a limit, and
     *         400 when the body is not valid OTLP
     */
    public IntakeBatch decode(String contentType, String contentEncoding, long contentLength, InputStream body) {
        boolean protobuf = isProtobuf(contentType);
        boolean gzip = isGzip(contentEncoding);
        if (contentLength > props.maxBodyBytes()) {
            throw OtlpIntakeException.tooLarge("The body is larger than %d bytes".formatted(props.maxBodyBytes()));
        }
        try {
            InputStream wire = new LimitedInputStream(new DeadlineInputStream(body, props.readTimeout()),
                    props.maxBodyBytes(),
                    "The body is larger than %d bytes".formatted(props.maxBodyBytes()));
            InputStream in = wire;
            if (gzip) {
                in = new LimitedInputStream(new GZIPInputStream(wire), props.maxDecodedBytes(),
                        "The body is larger than %d bytes after decompression".formatted(props.maxDecodedBytes()));
            }
            return protobuf ? decodeProtobuf(in) : decodeJson(in);
        } catch (IOException e) {
            if (isSocketTimeout(e)) {
                throw timeout();
            }
            throw OtlpIntakeException.malformed(
                    protobuf ? "The body is not a valid OTLP protobuf request" : "The body is not valid OTLP/JSON", e);
        }
    }

    private OtlpIntakeException timeout() {
        return OtlpIntakeException.timeout(
                "The body was not received in %d seconds".formatted(props.readTimeout().toSeconds()));
    }

    private static boolean isSocketTimeout(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof SocketTimeoutException) {
                return true;
            }
        }
        return false;
    }

    private static boolean isProtobuf(String contentType) {
        String type = contentType == null ? "" : contentType.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
        return switch (type) {
            case PROTOBUF -> true;
            case JSON -> false;
            default -> throw OtlpIntakeException.unsupportedMediaType(
                    "The Content-Type must be application/x-protobuf or application/json");
        };
    }

    private static boolean isGzip(String contentEncoding) {
        String encoding = contentEncoding == null ? "" : contentEncoding.strip().toLowerCase(Locale.ROOT);
        return switch (encoding) {
            case "" -> false;
            case "gzip" -> true;
            default -> throw OtlpIntakeException.unsupportedMediaType(
                    "The Content-Encoding must be gzip or absent");
        };
    }

    private IntakeBatch decodeProtobuf(InputStream in) throws IOException {
        CodedInputStream cis = CodedInputStream.newInstance(in);
        ParseCounter counter = new ParseCounter(props.maxSpans(), props.maxAttributes());
        List<IntakeBatch.Resource> resources = new ArrayList<>();
        for (int tag = cis.readTag(); tag != 0; tag = cis.readTag()) {
            if (tag == tagOf(FIELD_RESOURCE_SPANS, WIRE_LEN)) {
                int limit = cis.pushLimit(cis.readRawVarint32());
                IntakeBatch.Resource resource = readResourceSpans(cis, counter);
                if (!resource.spans().isEmpty()) {
                    resources.add(resource);
                }
                cis.popLimit(limit);
            } else {
                skip(cis, tag, FIELD_RESOURCE_SPANS);
            }
        }
        return new IntakeBatch(resources);
    }

    private static IntakeBatch.Resource readResourceSpans(CodedInputStream cis, ParseCounter counter)
            throws IOException {
        List<IntakeBatch.Attribute> attributes = new ArrayList<>();
        List<IntakeBatch.Span> spans = new ArrayList<>();
        for (int tag = cis.readTag(); tag != 0; tag = cis.readTag()) {
            if (tag == tagOf(FIELD_RESOURCE, WIRE_LEN)) {
                int limit = cis.pushLimit(cis.readRawVarint32());
                for (int t = cis.readTag(); t != 0; t = cis.readTag()) {
                    if (t == tagOf(FIELD_RESOURCE_ATTRIBUTES, WIRE_LEN)) {
                        readKeyValue(cis, counter, OtlpAttributeAllowlist.RESOURCE)
                                .ifPresent(a -> addFirstOfKey(attributes, a));
                    } else {
                        skip(cis, t, FIELD_RESOURCE_ATTRIBUTES);
                    }
                }
                cis.popLimit(limit);
            } else if (tag == tagOf(FIELD_SCOPE_SPANS, WIRE_LEN)) {
                int limit = cis.pushLimit(cis.readRawVarint32());
                for (int t = cis.readTag(); t != 0; t = cis.readTag()) {
                    if (t == tagOf(FIELD_SCOPE_SPAN_LIST, WIRE_LEN)) {
                        counter.span();
                        spans.add(readSpan(cis, counter));
                    } else {
                        skip(cis, t, FIELD_SCOPE_SPAN_LIST);
                    }
                }
                cis.popLimit(limit);
            } else {
                skip(cis, tag, FIELD_RESOURCE, FIELD_SCOPE_SPANS);
            }
        }
        return new IntakeBatch.Resource(attributes, spans);
    }

    private static IntakeBatch.Span readSpan(CodedInputStream cis, ParseCounter counter) throws IOException {
        int limit = cis.pushLimit(cis.readRawVarint32());
        String traceId = "";
        String spanId = "";
        String parentSpanId = "";
        int kind = 0;
        List<IntakeBatch.Attribute> attributes = new ArrayList<>();
        for (int tag = cis.readTag(); tag != 0; tag = cis.readTag()) {
            if (tag == tagOf(FIELD_TRACE_ID, WIRE_LEN)) {
                traceId = HexFormat.of().formatHex(cis.readByteArray());
            } else if (tag == tagOf(FIELD_SPAN_ID, WIRE_LEN)) {
                spanId = HexFormat.of().formatHex(cis.readByteArray());
            } else if (tag == tagOf(FIELD_PARENT_SPAN_ID, WIRE_LEN)) {
                parentSpanId = HexFormat.of().formatHex(cis.readByteArray());
            } else if (tag == tagOf(FIELD_KIND, WIRE_VARINT)) {
                long value = cis.readInt64();
                kind = value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE ? (int) value : -1;
            } else if (tag == tagOf(FIELD_SPAN_ATTRIBUTES, WIRE_LEN)) {
                readKeyValue(cis, counter, OtlpAttributeAllowlist.SPAN).ifPresent(a -> addFirstOfKey(attributes, a));
            } else {
                skip(cis, tag, FIELD_TRACE_ID, FIELD_SPAN_ID, FIELD_PARENT_SPAN_ID, FIELD_KIND,
                        FIELD_SPAN_ATTRIBUTES);
            }
        }
        cis.popLimit(limit);
        return new IntakeBatch.Span(traceId, spanId, parentSpanId, kind, attributes);
    }

    /** Reads one attribute. The value of a key that is not allowed is skipped and not decoded. */
    private static Optional<IntakeBatch.Attribute> readKeyValue(CodedInputStream cis, ParseCounter counter,
            Set<String> allowed) throws IOException {
        counter.attribute();
        int limit = cis.pushLimit(cis.readRawVarint32());
        String key = null;
        IntakeBatch.Value value = IntakeBatch.Value.other();
        for (int tag = cis.readTag(); tag != 0; tag = cis.readTag()) {
            if (tag == tagOf(FIELD_KEY, WIRE_LEN)) {
                key = cis.readStringRequireUtf8();
            } else if (tag == tagOf(FIELD_VALUE, WIRE_LEN)) {
                if (key == null || allowed.contains(key)) {
                    value = readAnyValue(cis);
                } else {
                    skip(cis, tag);
                }
            } else {
                skip(cis, tag, FIELD_KEY, FIELD_VALUE);
            }
        }
        cis.popLimit(limit);
        return key != null && allowed.contains(key)
                ? Optional.of(new IntakeBatch.Attribute(key, value)) : Optional.empty();
    }

    private static IntakeBatch.Value readAnyValue(CodedInputStream cis) throws IOException {
        int limit = cis.pushLimit(cis.readRawVarint32());
        IntakeBatch.Value value = IntakeBatch.Value.other();
        for (int tag = cis.readTag(); tag != 0; tag = cis.readTag()) {
            if (tag == tagOf(FIELD_STRING_VALUE, WIRE_LEN)) {
                value = IntakeBatch.Value.ofString(cis.readStringRequireUtf8());
            } else if (tag == tagOf(FIELD_BOOL_VALUE, WIRE_VARINT)) {
                value = IntakeBatch.Value.ofBool(cis.readBool());
            } else {
                value = IntakeBatch.Value.other();
                skip(cis, tag, FIELD_STRING_VALUE, FIELD_BOOL_VALUE);
            }
        }
        cis.popLimit(limit);
        return value;
    }

    private static int tagOf(int field, int wireType) {
        return (field << 3) | wireType;
    }

    /**
     * Skips a field that the decoder does not read. A field number in {@code knownFields} has the wrong wire type
     * here, because the caller already matched the right one, so the body is not valid.
     */
    private static void skip(CodedInputStream cis, int tag, int... knownFields) throws IOException {
        int field = tag >>> 3;
        for (int known : knownFields) {
            if (known == field) {
                throw OtlpIntakeException.malformed("The body is not a valid OTLP protobuf request");
            }
        }
        if (!cis.skipField(tag)) {
            throw OtlpIntakeException.malformed("The body is not a valid OTLP protobuf request");
        }
    }

    /**
     * Keeps the first attribute of each key only. Then a resource or a span holds at most one attribute for each
     * key of the allowlist, however many copies the body has.
     */
    private static void addFirstOfKey(List<IntakeBatch.Attribute> attributes, IntakeBatch.Attribute attribute) {
        if (attributes.stream().noneMatch(a -> a.key().equals(attribute.key()))) {
            attributes.add(attribute);
        }
    }

    /**
     * Streams the JSON token by token and binds no object, so that a deep or wide value that the gateway does not
     * keep costs no memory.
     */
    private IntakeBatch decodeJson(InputStream in) {
        ParseCounter counter = new ParseCounter(props.maxSpans(), props.maxAttributes());
        List<IntakeBatch.Resource> resources = new ArrayList<>();
        try (JsonParser parser = json.createParser(in)) {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                throw OtlpIntakeException.malformed("The body is not a JSON object");
            }
            while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
                String name = parser.currentName();
                parser.nextToken();
                if ("resourceSpans".equals(name) && isJsonArray(parser, name)) {
                    while (parser.nextToken() == JsonToken.START_OBJECT) {
                        IntakeBatch.Resource resource = readJsonResourceSpans(parser, counter);
                        if (!resource.spans().isEmpty()) {
                            resources.add(resource);
                        }
                    }
                    requireEndOfArray(parser);
                } else {
                    parser.skipChildren();
                }
            }
            if (parser.currentToken() != JsonToken.END_OBJECT) {
                throw OtlpIntakeException.malformed("The body is not valid OTLP/JSON");
            }
            if (parser.nextToken() != null) {
                throw OtlpIntakeException.malformed("The body has content after the JSON object");
            }
        } catch (StreamReadException e) {
            throw OtlpIntakeException.malformed("The body is not valid OTLP/JSON", e);
        } catch (tools.jackson.core.JacksonException e) {
            if (e.getCause() instanceof OtlpIntakeException limit) {
                throw limit;
            }
            if (isSocketTimeout(e)) {
                throw timeout();
            }
            throw OtlpIntakeException.malformed("The body is not valid OTLP/JSON", e);
        }
        return new IntakeBatch(resources);
    }

    private static IntakeBatch.Resource readJsonResourceSpans(JsonParser parser, ParseCounter counter) {
        List<IntakeBatch.Attribute> attributes = new ArrayList<>();
        List<IntakeBatch.Span> spans = new ArrayList<>();
        while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
            String name = parser.currentName();
            parser.nextToken();
            if ("resource".equals(name) && isJsonObject(parser, name)) {
                while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
                    String field = parser.currentName();
                    parser.nextToken();
                    if ("attributes".equals(field)) {
                        readJsonAttributes(parser, counter, OtlpAttributeAllowlist.RESOURCE, attributes);
                    } else {
                        parser.skipChildren();
                    }
                }
            } else if ("scopeSpans".equals(name) && isJsonArray(parser, name)) {
                while (parser.nextToken() == JsonToken.START_OBJECT) {
                    readJsonScopeSpans(parser, counter, spans);
                }
                requireEndOfArray(parser);
            } else {
                parser.skipChildren();
            }
        }
        return new IntakeBatch.Resource(attributes, spans);
    }

    private static void readJsonScopeSpans(JsonParser parser, ParseCounter counter, List<IntakeBatch.Span> spans) {
        while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
            String name = parser.currentName();
            parser.nextToken();
            if ("spans".equals(name) && isJsonArray(parser, name)) {
                while (parser.nextToken() == JsonToken.START_OBJECT) {
                    counter.span();
                    spans.add(readJsonSpan(parser, counter));
                }
                requireEndOfArray(parser);
            } else if ("scope".equals(name)) {
                isJsonObject(parser, name);
                parser.skipChildren();
            } else {
                parser.skipChildren();
            }
        }
    }

    private static IntakeBatch.Span readJsonSpan(JsonParser parser, ParseCounter counter) {
        String traceId = "";
        String spanId = "";
        String parentSpanId = "";
        int kind = 0;
        List<IntakeBatch.Attribute> attributes = new ArrayList<>();
        while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
            String name = parser.currentName();
            parser.nextToken();
            switch (name) {
                case "traceId" -> traceId = hex(name, scalarText(parser));
                case "spanId" -> spanId = hex(name, scalarText(parser));
                case "parentSpanId" -> parentSpanId = hex(name, scalarText(parser));
                case "kind" -> kind = jsonKind(parser);
                case "attributes" -> readJsonAttributes(parser, counter, OtlpAttributeAllowlist.SPAN, attributes);
                default -> parser.skipChildren();
            }
        }
        return new IntakeBatch.Span(traceId, spanId, parentSpanId, kind, attributes);
    }

    private static void readJsonAttributes(JsonParser parser, ParseCounter counter, Set<String> allowed,
            List<IntakeBatch.Attribute> attributes) {
        if (parser.currentToken() == JsonToken.VALUE_NULL) {
            return;
        }
        if (parser.currentToken() != JsonToken.START_ARRAY) {
            throw OtlpIntakeException.malformed("The attributes are not a JSON array");
        }
        while (parser.nextToken() == JsonToken.START_OBJECT) {
            counter.attribute();
            readJsonKeyValue(parser, allowed).ifPresent(a -> addFirstOfKey(attributes, a));
        }
        requireEndOfArray(parser);
    }

    /** Reads one attribute. The value of a key that is not allowed is skipped and not decoded. */
    private static Optional<IntakeBatch.Attribute> readJsonKeyValue(JsonParser parser, Set<String> allowed) {
        String key = null;
        IntakeBatch.Value value = IntakeBatch.Value.other();
        while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
            String name = parser.currentName();
            parser.nextToken();
            if ("key".equals(name)) {
                key = scalarText(parser);
            } else if ("value".equals(name) && (key == null || allowed.contains(key))) {
                value = readJsonAnyValue(parser);
            } else {
                parser.skipChildren();
            }
        }
        String checkedKey = key == null ? "" : key;
        return allowed.contains(checkedKey)
                ? Optional.of(new IntakeBatch.Attribute(checkedKey, value)) : Optional.empty();
    }

    /**
     * Reads the oneof of OTLP. The value is a string or a bool only when that field is the only field that is set;
     * every other value is {@code OTHER}.
     */
    private static IntakeBatch.Value readJsonAnyValue(JsonParser parser) {
        if (parser.currentToken() == JsonToken.VALUE_NULL) {
            return IntakeBatch.Value.other();
        }
        if (parser.currentToken() != JsonToken.START_OBJECT) {
            throw OtlpIntakeException.malformed("An attribute value is not a JSON object");
        }
        String text = null;
        Boolean flag = null;
        int fieldsSet = 0;
        while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
            String name = parser.currentName();
            JsonToken token = parser.nextToken();
            if (token == JsonToken.VALUE_NULL || !ANY_VALUE_FIELDS.contains(name)) {
                parser.skipChildren();
                continue;
            }
            fieldsSet++;
            if ("stringValue".equals(name) && token == JsonToken.VALUE_STRING) {
                text = parser.getString();
            } else if ("boolValue".equals(name) && token.isBoolean()) {
                flag = token == JsonToken.VALUE_TRUE;
            } else {
                parser.skipChildren();
            }
        }
        if (fieldsSet == 1 && text != null) {
            return IntakeBatch.Value.ofString(text);
        }
        if (fieldsSet == 1 && flag != null) {
            return IntakeBatch.Value.ofBool(flag);
        }
        return IntakeBatch.Value.other();
    }

    /** The text of a scalar token; {@code null} for a JSON null. A JSON object or array is a fault. */
    private static @Nullable String scalarText(JsonParser parser) {
        JsonToken token = parser.currentToken();
        if (token == JsonToken.VALUE_NULL) {
            return null;
        }
        if (!token.isScalarValue()) {
            throw OtlpIntakeException.malformed("A field that must be a scalar is a JSON %s".formatted(
                    token == JsonToken.START_ARRAY ? "array" : "object"));
        }
        return parser.getString();
    }

    /** True for an array, false for a null. Each other token is a fault. */
    private static boolean isJsonArray(JsonParser parser, String field) {
        return isJsonContainer(parser, field, JsonToken.START_ARRAY, "array");
    }

    /** True for an object, false for a null. Each other token is a fault. */
    private static boolean isJsonObject(JsonParser parser, String field) {
        return isJsonContainer(parser, field, JsonToken.START_OBJECT, "object");
    }

    private static boolean isJsonContainer(JsonParser parser, String field, JsonToken start, String kind) {
        JsonToken token = parser.currentToken();
        if (token == start) {
            return true;
        }
        if (token != JsonToken.VALUE_NULL) {
            throw OtlpIntakeException.malformed("The field %s is not a JSON %s".formatted(field, kind));
        }
        return false;
    }

    private static void requireEndOfArray(JsonParser parser) {
        if (parser.currentToken() != JsonToken.END_ARRAY) {
            throw OtlpIntakeException.malformed("The body is not valid OTLP/JSON");
        }
    }

    private static String hex(String field, @Nullable String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        try {
            HexFormat.of().parseHex(value);
        } catch (IllegalArgumentException e) {
            throw OtlpIntakeException.malformed("The %s is not hexadecimal".formatted(field), e);
        }
        return value.toLowerCase(Locale.ROOT);
    }

    private static int jsonKind(JsonParser parser) {
        JsonToken token = parser.currentToken();
        if (token == JsonToken.VALUE_NULL) {
            return 0;
        }
        if (token == JsonToken.VALUE_NUMBER_INT) {
            if (parser.getNumberType() == JsonParser.NumberType.BIG_INTEGER) {
                return -1;
            }
            long value = parser.getLongValue();
            return value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE ? (int) value : -1;
        }
        if (token == JsonToken.VALUE_STRING) {
            return switch (parser.getString()) {
                case "SPAN_KIND_UNSPECIFIED" -> 0;
                case "SPAN_KIND_INTERNAL" -> 1;
                case "SPAN_KIND_SERVER" -> 2;
                case "SPAN_KIND_CLIENT" -> 3;
                case "SPAN_KIND_PRODUCER" -> 4;
                case "SPAN_KIND_CONSUMER" -> 5;
                default -> -1;
            };
        }
        parser.skipChildren();
        return -1;
    }

    /**
     * Counts the spans and the attributes while the parse runs, so that the parse stops at a limit. Each attribute
     * counts, also an attribute that the decoder drops.
     */
    private static final class ParseCounter {

        private final int maxSpans;
        private final int maxAttributes;
        private int spans;
        private int attributes;

        ParseCounter(int maxSpans, int maxAttributes) {
            this.maxSpans = maxSpans;
            this.maxAttributes = maxAttributes;
        }

        void span() {
            if (++spans > maxSpans) {
                throw OtlpIntakeException.tooLarge("The request has more than %d spans".formatted(maxSpans));
            }
        }

        void attribute() {
            if (++attributes > maxAttributes) {
                throw OtlpIntakeException.tooLarge(
                        "The request has more than %d attributes".formatted(maxAttributes));
            }
        }
    }

    /**
     * Stops the read at the deadline. The check runs at each read. The deadline for the whole body is
     * {@code gateway.otlp.read-timeout}. A read that blocks ends at the socket timeout of the server,
     * {@code server.tomcat.connection-timeout} ({@code GATEWAY_SOCKET_READ_TIMEOUT}).
     */
    private static final class DeadlineInputStream extends InputStream {

        private final InputStream in;
        private final long deadlineNanos;
        private final Duration readTimeout;

        DeadlineInputStream(InputStream in, Duration readTimeout) {
            this.in = in;
            this.readTimeout = readTimeout;
            this.deadlineNanos = System.nanoTime() + readTimeout.toNanos();
        }

        @Override
        public int read() throws IOException {
            requireTimeLeft();
            int b = in.read();
            requireTimeLeft();
            return b;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            requireTimeLeft();
            int n = in.read(buffer, offset, length);
            requireTimeLeft();
            return n;
        }

        private void requireTimeLeft() {
            if (System.nanoTime() - deadlineNanos > 0) {
                throw OtlpIntakeException.timeout(
                        "The body was not received in %d seconds".formatted(readTimeout.toSeconds()));
            }
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }

    /** Stops the read at the limit. It asks for one byte more than the limit: that byte is the signal. */
    private static final class LimitedInputStream extends InputStream {

        private final InputStream in;
        private final long limit;
        private final String message;
        private long count;

        LimitedInputStream(InputStream in, long limit, String message) {
            this.in = in;
            this.limit = limit;
            this.message = message;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            int n = read(one, 0, 1);
            return n == -1 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (length == 0) {
                return 0;
            }
            int allowed = (int) Math.min(length, limit - count + 1);
            int n = in.read(buffer, offset, allowed);
            if (n > 0) {
                count += n;
                if (count > limit) {
                    throw OtlpIntakeException.tooLarge(message);
                }
            }
            return n;
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }
}

package io.cartogra.gateway.domain;

import com.google.protobuf.ByteString;
import io.cartogra.gateway.config.OtlpIntakeProperties;
import io.cartogra.gateway.domain.exception.OtlpIntakeException;
import io.opentelemetry.proto.collector.trace.v1.ExportTraceServiceRequest;
import io.opentelemetry.proto.common.v1.AnyValue;
import io.opentelemetry.proto.common.v1.KeyValue;
import io.opentelemetry.proto.resource.v1.Resource;
import io.opentelemetry.proto.trace.v1.ResourceSpans;
import io.opentelemetry.proto.trace.v1.ScopeSpans;
import io.opentelemetry.proto.trace.v1.Span;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OtlpRequestDecoderTest {

    private static final String TRACE = "5b8efff798038103d269b633813fc60c";
    private static final String SPAN = "eee19b7ec3c1b174";
    private static final String PARENT = "eee19b7ec3c1b173";

    private final OtlpRequestDecoder decoder = new OtlpRequestDecoder(
            new OtlpIntakeProperties(4_194_304, 8_388_608, 5000, 4, Duration.ofSeconds(10), 524_288,
                    250_000, 2, Duration.ofSeconds(10)));

    private static ByteString hex(String value) {
        return ByteString.copyFrom(HexFormat.of().parseHex(value));
    }

    private static KeyValue string(String key, String value) {
        return KeyValue.newBuilder().setKey(key).setValue(AnyValue.newBuilder().setStringValue(value)).build();
    }

    private static byte[] protobuf() {
        return ExportTraceServiceRequest.newBuilder().addResourceSpans(ResourceSpans.newBuilder()
                .setResource(Resource.newBuilder()
                        .addAttributes(string("service.name", "ledger"))
                        .addAttributes(string("telemetry.sdk.name", "opentelemetry"))
                        .addAttributes(KeyValue.newBuilder().setKey("process.pid")
                                .setValue(AnyValue.newBuilder().setIntValue(42))))
                .addScopeSpans(ScopeSpans.newBuilder().addSpans(Span.newBuilder()
                        .setTraceId(hex(TRACE)).setSpanId(hex(SPAN)).setParentSpanId(hex(PARENT))
                        .setName("GET /pay").setStartTimeUnixNano(1).setKindValue(3)
                        .addAttributes(string("peer.service", "payments"))
                        .addAttributes(KeyValue.newBuilder().setKey("messaging.destination.temporary")
                                .setValue(AnyValue.newBuilder().setBoolValue(true)))))).build().toByteArray();
    }

    private static final String JSON = """
            {"resourceSpans":[{"resource":{"attributes":[
              {"key":"service.name","value":{"stringValue":"ledger"}},
              {"key":"telemetry.sdk.name","value":{"stringValue":"opentelemetry"}},
              {"key":"process.pid","value":{"intValue":"42"}}]},
             "scopeSpans":[{"scope":{"name":"x"},"spans":[
              {"traceId":"%s","spanId":"%s","parentSpanId":"%s","name":"GET /pay","kind":3,
               "startTimeUnixNano":"1","events":[{"name":"e"}],
               "attributes":[{"key":"peer.service","value":{"stringValue":"payments"}},
                {"key":"messaging.destination.temporary","value":{"boolValue":true}}]}]}]}]}
            """.formatted(TRACE, SPAN, PARENT);

    private static byte[] gzip(byte[] data) throws IOException {
        var out = new ByteArrayOutputStream();
        try (var gz = new GZIPOutputStream(out)) {
            gz.write(data);
        }
        return out.toByteArray();
    }

    private IntakeBatch decode(String type, String encoding, byte[] body) {
        return decoder.decode(type, encoding, body.length, new ByteArrayInputStream(body));
    }

    @Test
    void protobufJsonAndGzipGiveTheSameBatch() throws Exception {
        IntakeBatch fromProtobuf = decode("application/x-protobuf", null, protobuf());
        IntakeBatch fromGzipProtobuf = decode("application/x-protobuf", "gzip", gzip(protobuf()));
        IntakeBatch fromJson = decode("application/json", null, JSON.getBytes(StandardCharsets.UTF_8));
        IntakeBatch fromGzipJson = decode("application/json; charset=utf-8", "GZIP",
                gzip(JSON.getBytes(StandardCharsets.UTF_8)));

        assertThat(fromProtobuf.spanCount()).isEqualTo(1);
        var span = fromProtobuf.resources().getFirst().spans().getFirst();
        assertThat(span.traceId()).isEqualTo(TRACE);
        assertThat(span.spanId()).isEqualTo(SPAN);
        assertThat(span.parentSpanId()).isEqualTo(PARENT);
        assertThat(span.kind()).isEqualTo(3);
        assertThat(fromProtobuf.resources().getFirst().attributes())
                .containsExactly(new IntakeBatch.Attribute("service.name", IntakeBatch.Value.ofString("ledger")));
        assertThat(fromGzipProtobuf).isEqualTo(fromProtobuf);
        assertThat(fromJson).isEqualTo(fromProtobuf);
        assertThat(fromGzipJson).isEqualTo(fromProtobuf);
    }

    @Test
    void attributeTypesAreKept() {
        IntakeBatch batch = decode("application/x-protobuf", null, protobuf());

        var spanAttributes = batch.resources().getFirst().spans().getFirst().attributes();
        assertThat(spanAttributes.get(0).value()).isEqualTo(IntakeBatch.Value.ofString("payments"));
        assertThat(spanAttributes.get(1).value()).isEqualTo(IntakeBatch.Value.ofBool(true));
    }

    @Test
    void jsonStringKindAndAbsentParentAreRead() {
        String body = """
                {"resourceSpans":[{"scopeSpans":[{"spans":[
                 {"traceId":"%s","spanId":"%s","kind":"SPAN_KIND_SERVER"}]}]}]}
                """.formatted(TRACE, SPAN);

        var span = decode("application/json", null, body.getBytes(StandardCharsets.UTF_8))
                .resources().getFirst().spans().getFirst();

        assertThat(span.kind()).isEqualTo(2);
        assertThat(span.parentSpanId()).isEmpty();
    }

    @Test
    void onlyTheFirstAllowlistedAttributeOfEachKeyIsKept() {
        var span = Span.newBuilder().setTraceId(hex(TRACE)).setSpanId(hex(SPAN));
        for (int i = 0; i < 100; i++) {
            span.addAttributes(string("http.route", "/junk/" + i));
        }
        span.addAttributes(string("peer.service", "payments"));
        span.addAttributes(string("peer.service", "other"));
        byte[] body = ExportTraceServiceRequest.newBuilder().addResourceSpans(ResourceSpans.newBuilder()
                .setResource(Resource.newBuilder().addAttributes(string("host.name", "a"))
                        .addAttributes(string("service.name", "ledger")))
                .addScopeSpans(ScopeSpans.newBuilder().addSpans(span))).build().toByteArray();

        StringBuilder junk = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            junk.append("{\"key\":\"http.route\",\"value\":{\"stringValue\":\"/junk/%d\"}},".formatted(i));
        }
        String json = """
                {"resourceSpans":[{"resource":{"attributes":[
                  {"key":"host.name","value":{"stringValue":"a"}},
                  {"key":"service.name","value":{"stringValue":"ledger"}}]},
                 "scopeSpans":[{"spans":[{"traceId":"%s","spanId":"%s","attributes":[%s
                  {"key":"peer.service","value":{"stringValue":"payments"}},
                  {"key":"peer.service","value":{"stringValue":"other"}}]}]}]}]}
                """.formatted(TRACE, SPAN, junk);

        for (IntakeBatch batch : new IntakeBatch[] {
            decode("application/x-protobuf", null, body),
            decode("application/json", null, json.getBytes(StandardCharsets.UTF_8))
        }) {
            var resource = batch.resources().getFirst();
            assertThat(resource.attributes()).extracting(IntakeBatch.Attribute::key).containsExactly("service.name");
            assertThat(resource.spans().getFirst().attributes())
                    .containsExactly(new IntakeBatch.Attribute("peer.service", IntakeBatch.Value.ofString("payments")));
        }
    }

    @Test
    void manyEmptyAttributesGive413() throws Exception {
        var span = Span.newBuilder().setTraceId(hex(TRACE)).setSpanId(hex(SPAN));
        KeyValue empty = KeyValue.getDefaultInstance();
        for (int i = 0; i < 1_000_000; i++) {
            span.addAttributes(empty);
        }
        byte[] body = gzip(ExportTraceServiceRequest.newBuilder().addResourceSpans(ResourceSpans.newBuilder()
                .addScopeSpans(ScopeSpans.newBuilder().addSpans(span))).build().toByteArray());
        assertThat(body.length).isLessThan(20_000);

        assertThatThrownBy(() -> decode("application/x-protobuf", "gzip", body))
                .isInstanceOfSatisfying(OtlpIntakeException.class, e -> {
                    assertThat(e.status()).isEqualTo(413);
                    assertThat(e.getMessage()).contains("250000 attributes");
                });
    }

    @Test
    void manyEmptyResourcesAreNotKept() {
        var request = ExportTraceServiceRequest.newBuilder();
        for (int i = 0; i < 10_000; i++) {
            request.addResourceSpans(ResourceSpans.getDefaultInstance());
        }
        byte[] body = request.build().toByteArray();
        String json = "{\"resourceSpans\":[" + String.join(",", java.util.Collections.nCopies(10_000, "{}")) + "]}";

        assertThat(decode("application/x-protobuf", null, body).resources()).isEmpty();
        assertThat(decode("application/json", null, json.getBytes(StandardCharsets.UTF_8)).resources()).isEmpty();
    }

    @Test
    void jsonValueOfADroppedKeyIsSkippedAndNotBound() {
        String deep = "[" + "{\"a\":1},".repeat(100_000) + "{}]";
        String body = """
                {"resourceSpans":[{"resource":{"attributes":[
                  {"key":"big","value":{"arrayValue":{"values":%s}}},
                  {"key":"service.name","value":{"stringValue":"ledger"}}]},
                 "scopeSpans":[{"spans":[{"traceId":"%s","spanId":"%s"}]}]}]}
                """.formatted(deep, TRACE, SPAN);

        var resource = decode("application/json", null, body.getBytes(StandardCharsets.UTF_8))
                .resources().getFirst();

        assertThat(resource.attributes()).extracting(IntakeBatch.Attribute::key).containsExactly("service.name");
    }

    @Test
    void slowBodyGives408AfterTheReadTimeout() {
        var slowDecoder = new OtlpRequestDecoder(new OtlpIntakeProperties(4_194_304, 8_388_608, 5000, 4,
                Duration.ofSeconds(10), 524_288, 250_000, 2, Duration.ofMillis(100)));
        InputStream slow = new InputStream() {
            @Override
            public int read() {
                return 'x';
            }

            @Override
            public int read(byte[] buffer, int offset, int length) {
                try {
                    Thread.sleep(30);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                buffer[offset] = ' ';
                return 1;
            }
        };

        assertThatThrownBy(() -> slowDecoder.decode("application/json", null, -1, slow))
                .isInstanceOfSatisfying(OtlpIntakeException.class, e -> {
                    assertThat(e.status()).isEqualTo(408);
                    assertThat(e.errorCode()).isEqualTo("OTLP_TIMEOUT");
                });
    }

    @Test
    void wrongShapeJsonGives400() {
        for (String body : new String[] {
                "{\"resourceSpans\": {}}",
                "{\"resourceSpans\": 1}",
                "{\"resourceSpans\":[{\"resource\":[]}]}",
                "{\"resourceSpans\":[{\"scopeSpans\": {}}]}",
                "{\"resourceSpans\":[{\"scopeSpans\":[{\"spans\": {}}]}]}",
                "{\"resourceSpans\":[{\"scopeSpans\":[{\"scope\": []}]}]}",
                "{\"resourceSpans\":[{\"resource\":{\"attributes\": {}}}]}"}) {
            assertThatThrownBy(() -> decode("application/json", null, body.getBytes(StandardCharsets.UTF_8)))
                    .as(body)
                    .isInstanceOfSatisfying(OtlpIntakeException.class, e -> {
                        assertThat(e.status()).isEqualTo(400);
                        assertThat(e.errorCode()).isEqualTo("OTLP_MALFORMED");
                    });
        }
    }

    @Test
    void nullShapesInJsonAreAccepted() {
        var body = "{\"resourceSpans\":[{\"resource\":null,\"scopeSpans\":[{\"scope\":null,\"spans\":null}]}]}";

        assertThat(decode("application/json", null, body.getBytes(StandardCharsets.UTF_8)).spanCount()).isZero();
    }

    @Test
    void knownFieldWithWrongWireTypeGives400() {
        byte[][] bodies = {
                {0x08, 0x01},
                {0x0A, 0x02, 0x10, 0x01},
                {0x0A, 0x04, 0x0A, 0x02, 0x08, 0x01},
                {0x0A, 0x06, 0x12, 0x04, 0x12, 0x02, 0x08, 0x01}};
        for (byte[] body : bodies) {
            assertThatThrownBy(() -> decode("application/x-protobuf", null, body))
                    .as(HexFormat.of().formatHex(body))
                    .isInstanceOfSatisfying(OtlpIntakeException.class, e -> {
                        assertThat(e.status()).isEqualTo(400);
                        assertThat(e.errorCode()).isEqualTo("OTLP_MALFORMED");
                    });
        }
    }

    @Test
    void jsonWithContentAfterTheObjectGives400() {
        String[] bodies = {"{\"resourceSpans\":[]} not json", "{\"resourceSpans\":[]}{}", "{} 1"};
        for (String body : bodies) {
            assertThatThrownBy(() -> decode("application/json", null, body.getBytes(StandardCharsets.UTF_8)))
                    .as(body)
                    .isInstanceOfSatisfying(OtlpIntakeException.class, e -> {
                        assertThat(e.status()).isEqualTo(400);
                        assertThat(e.errorCode()).isEqualTo("OTLP_MALFORMED");
                    });
        }
    }

    @Test
    void jsonWithTrailingWhitespaceIsAccepted() {
        assertThat(decode("application/json", null, "{}\n  ".getBytes(StandardCharsets.UTF_8)).spanCount()).isZero();
    }

    @Test
    void unknownProtobufFieldIsSkipped() {
        assertThat(decode("application/x-protobuf", null, new byte[] {0x38, 0x01}).spanCount()).isZero();
    }

    @Test
    void blockedReadThatTimesOutGives408() {
        InputStream stalled = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new SocketTimeoutException("Read timed out");
            }

            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                throw new SocketTimeoutException("Read timed out");
            }
        };
        for (String type : new String[] {"application/json", "application/x-protobuf"}) {
            assertThatThrownBy(() -> decoder.decode(type, null, 100, stalled))
                    .as(type)
                    .isInstanceOfSatisfying(OtlpIntakeException.class, e -> {
                        assertThat(e.status()).isEqualTo(408);
                        assertThat(e.errorCode()).isEqualTo("OTLP_TIMEOUT");
                    });
        }
    }

    @Test
    void emptyRequestGivesEmptyBatch() {
        assertThat(decode("application/x-protobuf", null, new byte[0]).spanCount()).isZero();
        assertThat(decode("application/json", null, "{}".getBytes(StandardCharsets.UTF_8)).spanCount()).isZero();
    }

    @Test
    void bodyOverTheLimitGives413WithoutReadingMore() {
        var read = new AtomicLong();
        byte[] prefix = "{\"unknown\":\"".getBytes(StandardCharsets.UTF_8);
        InputStream endless = new InputStream() {
            @Override
            public int read() {
                throw new AssertionError("The decoder must read in blocks");
            }

            @Override
            public int read(byte[] buffer, int offset, int length) {
                int n = Math.min(length, 8192);
                for (int i = 0; i < n; i++) {
                    long position = read.get() + i;
                    buffer[offset + i] = position < prefix.length ? prefix[(int) position] : (byte) 'a';
                }
                read.addAndGet(n);
                return n;
            }
        };

        assertThatThrownBy(() -> decoder.decode("application/json", null, -1, endless))
                .isInstanceOfSatisfying(OtlpIntakeException.class, e -> {
                    assertThat(e.status()).isEqualTo(413);
                    assertThat(e.errorCode()).isEqualTo("OTLP_TOO_LARGE");
                });
        assertThat(read.get()).isLessThanOrEqualTo(4_194_304L + 1);
    }

    @Test
    void contentLengthOverTheLimitGives413BeforeTheRead() {
        InputStream neverRead = new InputStream() {
            @Override
            public int read() {
                throw new AssertionError("The body must not be read");
            }
        };

        assertThatThrownBy(() -> decoder.decode("application/x-protobuf", null, 4_194_305L, neverRead))
                .isInstanceOfSatisfying(OtlpIntakeException.class, e -> assertThat(e.status()).isEqualTo(413));
    }

    @Test
    void gzipBombStopsAtTheDecodedLimit() throws Exception {
        byte[] bomb = ExportTraceServiceRequest.newBuilder().addResourceSpans(ResourceSpans.newBuilder()
                .setResource(Resource.newBuilder()
                        .addAttributes(string("x", "a".repeat(9 * 1024 * 1024))))).build().toByteArray();
        byte[] compressed = gzip(bomb);
        assertThat(compressed.length).isLessThan(100_000);

        assertThatThrownBy(() -> decode("application/x-protobuf", "gzip", compressed))
                .isInstanceOfSatisfying(OtlpIntakeException.class, e -> {
                    assertThat(e.status()).isEqualTo(413);
                    assertThat(e.getMessage()).contains("after decompression");
                });
    }

    @Test
    void moreThanMaxSpansGives413() {
        var scope = ScopeSpans.newBuilder();
        for (int i = 0; i < 5001; i++) {
            scope.addSpans(Span.newBuilder().setTraceId(hex(TRACE)).setSpanId(hex(SPAN)));
        }
        byte[] body = ExportTraceServiceRequest.newBuilder()
                .addResourceSpans(ResourceSpans.newBuilder().addScopeSpans(scope)).build().toByteArray();

        assertThatThrownBy(() -> decode("application/x-protobuf", null, body))
                .isInstanceOfSatisfying(OtlpIntakeException.class, e -> assertThat(e.status()).isEqualTo(413));
    }

    @Test
    void unsupportedContentTypeAndEncodingGive415() {
        assertThatThrownBy(() -> decode("text/plain", null, protobuf()))
                .isInstanceOfSatisfying(OtlpIntakeException.class, e -> {
                    assertThat(e.status()).isEqualTo(415);
                    assertThat(e.errorCode()).isEqualTo("OTLP_UNSUPPORTED_MEDIA_TYPE");
                });
        assertThatThrownBy(() -> decode(null, null, protobuf()))
                .isInstanceOfSatisfying(OtlpIntakeException.class, e -> assertThat(e.status()).isEqualTo(415));
        assertThatThrownBy(() -> decode("application/x-protobuf", "br", protobuf()))
                .isInstanceOfSatisfying(OtlpIntakeException.class, e -> assertThat(e.status()).isEqualTo(415));
    }

    @Test
    void brokenBodiesGive400() throws Exception {
        byte[] garbage = "this is not otlp".getBytes(StandardCharsets.UTF_8);
        byte[] truncated = Arrays.copyOf(protobuf(), 20);

        for (Runnable attempt : new Runnable[] {
            () -> decode("application/x-protobuf", null, garbage),
            () -> decode("application/x-protobuf", null, truncated),
            () -> decode("application/x-protobuf", "gzip", garbage),
            () -> decode("application/json", null, garbage),
            () -> decode("application/json", null, "{\"resourceSpans\":[".getBytes(StandardCharsets.UTF_8)),
            () -> decode("application/json", null, "[]".getBytes(StandardCharsets.UTF_8)),
            () -> decode("application/json", null,
                    JSON.replace(TRACE, "zz8efff798038103d269b633813fc60c").getBytes(StandardCharsets.UTF_8))
        }) {
            assertThatThrownBy(attempt::run)
                    .isInstanceOfSatisfying(OtlpIntakeException.class, e -> {
                        assertThat(e.status()).isEqualTo(400);
                        assertThat(e.errorCode()).isEqualTo("OTLP_MALFORMED");
                    });
        }
    }
}

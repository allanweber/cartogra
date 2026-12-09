package io.cartogra.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.protobuf.ByteString;
import io.cartogra.gateway.domain.ApiKeyAuthenticator;
import io.cartogra.gateway.infrastructure.jwt.JwtClaims;
import io.cartogra.gateway.infrastructure.jwt.JwtTokenProvider;
import io.cartogra.test.KafkaTestSupport;
import io.opentelemetry.proto.collector.trace.v1.ExportTraceServiceRequest;
import io.opentelemetry.proto.common.v1.AnyValue;
import io.opentelemetry.proto.common.v1.KeyValue;
import io.opentelemetry.proto.resource.v1.Resource;
import io.opentelemetry.proto.trace.v1.ResourceSpans;
import io.opentelemetry.proto.trace.v1.ScopeSpans;
import io.opentelemetry.proto.trace.v1.Span;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.TopicExistsException;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * S-2 to S-6 and S-11: the trusted OTLP intake against a real servlet container, Postgres, Redis, and a Kafka
 * broker. The protobuf bodies come from the generated classes of {@code opentelemetry-proto}, so the
 * hand-written decoder is checked against real encodings. A record on the topic proves a write. No record
 * proves a refusal.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OtlpIntakeIT extends AbstractGatewayIT {

    private static final String PATH = "/api/otlp/v1/traces";
    private static final String TOPIC = "cartogra.observability.spans";
    private static final String KEY_HEADER = "X-Cartogra-Api-Key";
    private static final String PROTOBUF = "application/x-protobuf";
    private static final String TRACE_ID = "5b8efff798038103d269b633813fc60c";
    private static final String SPAN_ID = "eee19b7ec3c1b174";
    private static final String PARENT_ID = "eee19b7ec3c1b173";
    private static final Duration NO_RECORD_WAIT = Duration.ofSeconds(30);
    private static final Duration ASSIGNMENT_WAIT = Duration.ofSeconds(15);

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final ObjectMapper JSON = JsonMapper.builder().build();

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KafkaTestSupport.KAFKA::getBootstrapServers);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private io.cartogra.gateway.config.OtlpIntakeProperties intakeProperties;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    private UUID tenantA;
    private UUID tenantB;
    private UUID userA;
    private String keyA;

    @BeforeEach
    void seed() throws Exception {
        createTopic();
        tenantA = UUID.randomUUID();
        tenantB = UUID.randomUUID();
        userA = UUID.randomUUID();
        superuserJdbc().update("""
            INSERT INTO users (id, tenant_id, email, auth_provider) VALUES (:id, :tenantId, :email, 'local')
            """, new MapSqlParameterSource().addValue("id", userA).addValue("tenantId", tenantA)
            .addValue("email", userA + "@test.com"));
        seedTenant(tenantA, "business", null, null);
        keyA = "ctg_live_" + UUID.randomUUID();
        seedKey(keyA, tenantA, new String[] {"spans:write"}, null);
    }


    @Test
    void writesMinimisedRecordWithKeyTenant() throws Exception {
        byte[] body = gzip(request(tenantB, spanBuilder().build()).toByteArray());

        Response response = post(keyA, PROTOBUF, "gzip", body);

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body()).isEmpty();
        assertThat(response.contentType()).startsWith(PROTOBUF);
        List<ConsumerRecord<String, String>> records = awaitRecords(1, tenantA, tenantB);
        assertThat(records).hasSize(1);
        assertThat(records.get(0).key()).isEqualTo(tenantA.toString());
        String value = records.get(0).value();
        assertThat(JSON.readTree(value)).isEqualTo(JSON.readTree(expectedRecord(tenantA)));
        assertThat(value).doesNotContain(tenantB.toString(), "http.url", "db.statement", "SELECT", "secret",
            "exception", "links", "events", "\"name\"");
    }


    @Test
    void stalledBodyGives408AndFreesPermits() throws Exception {
        int permits = intakeProperties.maxConcurrentPerTenant();
        long start = System.nanoTime();
        List<java.util.concurrent.CompletableFuture<String>> stalled = new ArrayList<>();
        for (int i = 0; i < permits; i++) {
            stalled.add(java.util.concurrent.CompletableFuture.supplyAsync(this::stalledRequest));
        }
        Thread.sleep(1_000);

        Response whileHeld = post(keyA, PROTOBUF, null, request(tenantA, spanBuilder().build()).toByteArray());
        assertThat(whileHeld.status()).isEqualTo(503);

        for (java.util.concurrent.CompletableFuture<String> future : stalled) {
            String answer = future.get(15, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(answer).startsWith("HTTP/1.1 408");
            assertThat(answer).contains("OTLP_TIMEOUT");
        }
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
        assertThat(elapsed).isLessThan(Duration.ofSeconds(12));
        assertThat(post(keyA, PROTOBUF, null, request(tenantA, spanBuilder().build()).toByteArray()).status())
            .isEqualTo(200);
    }

    private String stalledRequest() {
        try (java.net.Socket socket = new java.net.Socket("localhost", port)) {
            socket.setSoTimeout(15_000);
            String head = "POST " + PATH + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: " + PROTOBUF + "\r\n"
                + KEY_HEADER + ": " + keyA + "\r\nContent-Length: 100\r\nConnection: close\r\n\r\n";
            socket.getOutputStream().write(head.getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            return readResponse(socket.getInputStream());
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static String readResponse(java.io.InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream head = new java.io.ByteArrayOutputStream();
        while (!head.toString(StandardCharsets.US_ASCII).endsWith("\r\n\r\n")) {
            int next = in.read();
            if (next < 0) {
                break;
            }
            head.write(next);
        }
        String headers = head.toString(StandardCharsets.US_ASCII);
        StringBuilder body = new StringBuilder();
        while (true) {
            java.io.ByteArrayOutputStream line = new java.io.ByteArrayOutputStream();
            int next;
            while ((next = in.read()) >= 0 && next != '\n') {
                line.write(next);
            }
            int size = line.size() == 0 ? 0 : Integer.parseInt(line.toString(StandardCharsets.US_ASCII).trim(), 16);
            if (next < 0 || size == 0) {
                break;
            }
            body.append(new String(in.readNBytes(size), StandardCharsets.UTF_8));
            in.readNBytes(2);
        }
        return headers + body;
    }

    @Test
    void kafkaFailureGives503WithRetryAfter() throws Exception {
        DefaultKafkaProducerFactory<String, String> factory =
            (DefaultKafkaProducerFactory<String, String>) kafkaTemplate.getProducerFactory();
        Object bootstrap = factory.getConfigurationProperties().get(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG);
        Object maxBlock = factory.getConfigurationProperties().get(ProducerConfig.MAX_BLOCK_MS_CONFIG);
        factory.updateConfigs(Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:1",
            ProducerConfig.MAX_BLOCK_MS_CONFIG, 500));
        factory.reset();
        Response response;
        try {
            response = post(keyA, PROTOBUF, null, request(tenantA, spanBuilder().build()).toByteArray());
        } finally {
            factory.updateConfigs(Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap));
            if (maxBlock == null) {
                factory.removeConfig(ProducerConfig.MAX_BLOCK_MS_CONFIG);
            } else {
                factory.updateConfigs(Map.of(ProducerConfig.MAX_BLOCK_MS_CONFIG, maxBlock));
            }
            factory.reset();
        }

        assertThat(response.status()).isEqualTo(503);
        assertThat(response.retryAfter()).isEqualTo("5");
        var envelope = JSON.readTree(response.body());
        assertThat(envelope.path("error").path("code").asString()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(envelope.path("error").path("message").asString()).isNotBlank();
        assertThat(envelope.path("traceId").asString()).matches("[0-9a-f]{32}");
        assertThat(post(keyA, PROTOBUF, null, request(tenantA, spanBuilder().build()).toByteArray()).status())
            .isEqualTo(200);
    }

    @Test
    void jsonAndProtobufGiveSameRecord() throws Exception {
        Response protobuf = post(keyA, PROTOBUF, null, request(tenantB, spanBuilder().build()).toByteArray());
        String json = """
            {"resourceSpans":[{"resource":{"attributes":[
              {"key":"service.name","value":{"stringValue":"ledger"}},
              {"key":"cartogra.tenant.id","value":{"stringValue":"%s"}},
              {"key":"telemetry.sdk.name","value":{"stringValue":"opentelemetry"}}]},
             "scopeSpans":[{"scope":{"name":"lib"},"spans":[{
               "traceId":"%s","spanId":"%s","parentSpanId":"%s","name":"GET /secret",
               "kind":"SPAN_KIND_CLIENT","startTimeUnixNano":"1","endTimeUnixNano":"2",
               "attributes":[
                 {"key":"http.url","value":{"stringValue":"https://example.test/secret?token=1"}},
                 {"key":"peer.service","value":{"stringValue":"payments"}},
                 {"key":"db.statement","value":{"stringValue":"SELECT 1"}},
                 {"key":"db.system","value":{"stringValue":"postgresql"}},
                 {"key":"http.request.method","value":{"stringValue":"GET"}}],
               "events":[{"name":"exception"}],
               "links":[{"traceId":"%s","spanId":"%s"}]}]}]}]}
            """.formatted(tenantB, TRACE_ID, SPAN_ID, PARENT_ID, TRACE_ID, PARENT_ID);

        Response jsonResponse = post(keyA, "application/json", null, json.getBytes(StandardCharsets.UTF_8));

        assertThat(protobuf.status()).isEqualTo(200);
        assertThat(jsonResponse.status()).isEqualTo(200);
        assertThat(new String(jsonResponse.body(), StandardCharsets.UTF_8)).isEqualTo("{}");
        assertThat(jsonResponse.contentType()).startsWith("application/json");
        List<ConsumerRecord<String, String>> records = awaitRecords(2, tenantA);
        assertThat(records).hasSize(2);
        assertThat(records.get(1).value()).isEqualTo(records.get(0).value());
        assertThat(JSON.readTree(records.get(1).value())).isEqualTo(JSON.readTree(expectedRecord(tenantA)));
    }


    /** S-11 (BR-16): a key of a deleted tenant gets 401 and writes no record. */
    @Test
    void keyOfADeletedTenantIsUnauthorized() throws Exception {
        UUID deletedTenant = UUID.randomUUID();
        seedTenant(deletedTenant, "business", null, null);
        String raw = "ctg_live_" + UUID.randomUUID();
        seedKey(raw, deletedTenant, new String[] {"spans:write"}, null);
        byte[] body = request(deletedTenant, spanBuilder().build()).toByteArray();
        assertThat(post(raw, PROTOBUF, null, body).status()).isEqualTo(200);

        superuserJdbc().update("UPDATE tenants SET deleted_at = now() WHERE id = :id",
            new MapSqlParameterSource("id", deletedTenant));

        assertThat(post(raw, PROTOBUF, null, body).status()).isEqualTo(401);
    }

    @Test
    void refusesWrongCredentials() throws Exception {
        String revoked = "ctg_live_" + UUID.randomUUID();
        seedKey(revoked, tenantA, new String[] {"spans:write"}, Instant.now().minusSeconds(60));
        String ciCheck = "ctg_live_" + UUID.randomUUID();
        seedKey(ciCheck, tenantA, new String[] {"ci:check"}, null);
        byte[] body = request(tenantA, spanBuilder().build()).toByteArray();

        assertThat(post(revoked, PROTOBUF, null, body).status()).isEqualTo(401);
        assertThat(post(ciCheck, PROTOBUF, null, body).status()).isEqualTo(403);
        assertThat(postWithJwt(jwt(tenantA, "ADMIN"), body).status()).isEqualTo(403);
        assertThat(post(null, PROTOBUF, null, body).status()).isEqualTo(401);

        assertNoRecord(tenantA);
    }


    @Test
    void refusesOversizeAndBrokenRequests() throws Exception {
        assertThat(postRaw(keyA, PROTOBUF, null, new byte[5 * 1024 * 1024]).status()).isEqualTo(413);
        assertThat(postRaw(keyA, PROTOBUF, "gzip", gzip(unknownField(9 * 1024 * 1024))).status()).isEqualTo(413);
        ExportTraceServiceRequest.Builder many = ExportTraceServiceRequest.newBuilder();
        ScopeSpans.Builder scope = ScopeSpans.newBuilder();
        for (int i = 0; i < 5001; i++) {
            scope.addSpans(spanBuilder().build());
        }
        many.addResourceSpans(ResourceSpans.newBuilder().setResource(resource(tenantA)).addScopeSpans(scope));
        assertThat(postRaw(keyA, PROTOBUF, null, many.build().toByteArray()).status()).isEqualTo(413);
        byte[] valid = request(tenantA, spanBuilder().build()).toByteArray();
        assertThat(postRaw(keyA, "text/plain", null, valid).status()).isEqualTo(415);
        assertThat(postRaw(keyA, PROTOBUF, "br", valid).status()).isEqualTo(415);

        Response shortTraceId = postRaw(keyA, PROTOBUF, null, request(tenantA,
            spanBuilder().setTraceId(ByteString.copyFrom(new byte[15])).build()).toByteArray());
        assertThat(shortTraceId.status()).isEqualTo(400);
        assertThat(new String(shortTraceId.body(), StandardCharsets.UTF_8)).contains("traceId");
        assertThat(postRaw(keyA, PROTOBUF, null, request(tenantA,
            spanBuilder().setSpanId(ByteString.copyFrom(new byte[8])).build()).toByteArray()).status())
            .isEqualTo(400);
        assertThat(postRaw(keyA, PROTOBUF, null, request(tenantA,
            spanBuilder().setKindValue(9).build()).toByteArray()).status()).isEqualTo(400);
        ExportTraceServiceRequest noService = ExportTraceServiceRequest.newBuilder()
            .addResourceSpans(ResourceSpans.newBuilder().setResource(Resource.newBuilder()
                    .addAttributes(string("telemetry.sdk.name", "x")))
                .addScopeSpans(ScopeSpans.newBuilder().addSpans(spanBuilder().build()))).build();
        assertThat(postRaw(keyA, PROTOBUF, null, noService.toByteArray()).status()).isEqualTo(400);
        assertThat(postRaw(keyA, PROTOBUF, null, request(tenantA, spanBuilder()
            .addAttributes(string("server.address", "p".repeat(300))).build()).toByteArray()).status())
            .isEqualTo(400);
        byte[] garbage = new byte[64];
        java.util.Arrays.fill(garbage, (byte) 0xFF);
        assertThat(postRaw(keyA, PROTOBUF, null, garbage).status()).isEqualTo(400);
        assertThat(postRaw(keyA, "application/json", null, "not json".getBytes(StandardCharsets.UTF_8)).status())
            .isEqualTo(400);

        assertNoRecord(tenantA, tenantB);
    }


    @Test
    void tenantBucketIsSharedByKeys() throws Exception {
        UUID freeTenant = UUID.randomUUID();
        seedTenant(freeTenant, "free", null, null);
        String first = "ctg_live_" + UUID.randomUUID();
        String second = "ctg_live_" + UUID.randomUUID();
        UUID firstId = seedKey(first, freeTenant, new String[] {"spans:write"}, null);
        UUID secondId = seedKey(second, freeTenant, new String[] {"spans:write"}, null);
        byte[] body = request(freeTenant, spanBuilder().build()).toByteArray();

        List<Response> responses = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            responses.add(post(first, PROTOBUF, null, body));
            responses.add(post(second, PROTOBUF, null, body));
        }

        assertThat(responses.stream().filter(r -> r.status() == 200)).hasSize(10);
        List<Response> limited = responses.stream().filter(r -> r.status() == 429).toList();
        assertThat(limited).hasSize(2);
        assertThat(limited).allSatisfy(r -> assertThat(r.retryAfter()).isNotNull());
        assertThat(redis.hasKey("rate_limit:tenant:" + freeTenant + ":otlp.tokens")).isTrue();
        assertThat(redis.hasKey("rate_limit:apikey:" + firstId + ":default.tokens")).isFalse();
        assertThat(redis.hasKey("rate_limit:apikey:" + secondId + ":default.tokens")).isFalse();
        assertThat(awaitRecords(10, freeTenant)).hasSize(10);
    }


    private static Span.Builder spanBuilder() {
        return Span.newBuilder()
            .setTraceId(bytes(TRACE_ID))
            .setSpanId(bytes(SPAN_ID))
            .setParentSpanId(bytes(PARENT_ID))
            .setName("GET /secret")
            .setKind(Span.SpanKind.SPAN_KIND_CLIENT)
            .setStartTimeUnixNano(1L)
            .setEndTimeUnixNano(2L)
            .addAttributes(string("http.url", "https://example.test/secret?token=1"))
            .addAttributes(string("peer.service", "payments"))
            .addAttributes(string("db.statement", "SELECT 1"))
            .addAttributes(string("db.system", "postgresql"))
            .addAttributes(string("http.request.method", "GET"))
            .addEvents(Span.Event.newBuilder().setName("exception").setTimeUnixNano(1L))
            .addLinks(Span.Link.newBuilder().setTraceId(bytes(TRACE_ID)).setSpanId(bytes(PARENT_ID)));
    }

    private static Resource resource(UUID bodyTenant) {
        return Resource.newBuilder()
            .addAttributes(string("service.name", "ledger"))
            .addAttributes(string("cartogra.tenant.id", bodyTenant.toString()))
            .addAttributes(string("telemetry.sdk.name", "opentelemetry"))
            .build();
    }

    private static ExportTraceServiceRequest request(UUID bodyTenant, Span span) {
        return ExportTraceServiceRequest.newBuilder()
            .addResourceSpans(ResourceSpans.newBuilder().setResource(resource(bodyTenant))
                .addScopeSpans(ScopeSpans.newBuilder().addSpans(span)))
            .build();
    }

    private static KeyValue string(String key, String value) {
        return KeyValue.newBuilder().setKey(key).setValue(AnyValue.newBuilder().setStringValue(value)).build();
    }

    private static ByteString bytes(String hex) {
        return ByteString.copyFrom(HexFormat.of().parseHex(hex));
    }

    private static String expectedRecord(UUID tenant) {
        return """
            {"resourceSpans":[{"resource":{"attributes":[
              {"key":"service.name","value":{"stringValue":"ledger"}},
              {"key":"cartogra.tenant.id","value":{"stringValue":"%s"}}]},
             "scopeSpans":[{"spans":[{"traceId":"%s","spanId":"%s","parentSpanId":"%s","kind":3,"attributes":[
               {"key":"peer.service","value":{"stringValue":"payments"}},
               {"key":"db.system","value":{"stringValue":"postgresql"}},
               {"key":"http.request.method","value":{"stringValue":"GET"}}]}]}]}]}
            """.formatted(tenant, TRACE_ID, SPAN_ID, PARENT_ID);
    }

    /** A protobuf body with one unknown field of the given size: the decoder reads all bytes to skip it. */
    private static byte[] unknownField(int size) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(size + 16);
        com.google.protobuf.CodedOutputStream cos = com.google.protobuf.CodedOutputStream.newInstance(out);
        try {
            cos.writeByteArray(15, new byte[size]);
            cos.flush();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toByteArray();
    }

    private static byte[] gzip(byte[] data) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(data);
        }
        return out.toByteArray();
    }


    private record Response(int status, byte[] body, String contentType, String retryAfter) {}

    private Response post(String rawKey, String contentType, String contentEncoding, byte[] body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + PATH))
            .header("Content-Type", contentType)
            .POST(HttpRequest.BodyPublishers.ofByteArray(body));
        if (rawKey != null) {
            builder.header(KEY_HEADER, rawKey);
        }
        if (contentEncoding != null) {
            builder.header("Content-Encoding", contentEncoding);
        }
        return send(builder);
    }

    /**
     * Posts over a plain socket with {@code Connection: close}. The gateway refuses a bad body before it reads
     * all of it, so a client library can fail or wait on a connection that the server closed. This helper
     * reads the answer to the end and ignores a write error.
     */
    private Response postRaw(String rawKey, String contentType, String contentEncoding, byte[] body)
            throws Exception {
        try (java.net.Socket socket = new java.net.Socket("localhost", port)) {
            socket.setSoTimeout(15_000);
            StringBuilder head = new StringBuilder("POST " + PATH + " HTTP/1.1\r\nHost: localhost\r\n")
                .append("Content-Type: ").append(contentType).append("\r\n")
                .append(KEY_HEADER).append(": ").append(rawKey).append("\r\n")
                .append("Content-Length: ").append(body.length).append("\r\nConnection: close\r\n");
            if (contentEncoding != null) {
                head.append("Content-Encoding: ").append(contentEncoding).append("\r\n");
            }
            head.append("\r\n");
            java.io.OutputStream out = socket.getOutputStream();
            Thread writer = Thread.ofVirtual().start(() -> {
                try {
                    out.write(head.toString().getBytes(StandardCharsets.US_ASCII));
                    out.write(body);
                    out.flush();
                } catch (java.io.IOException _) {
                }
            });
            ByteArrayOutputStream answer = new ByteArrayOutputStream();
            try {
                socket.getInputStream().transferTo(answer);
            } catch (java.io.IOException _) {
            }
            writer.join();
            String text = answer.toString(StandardCharsets.UTF_8);
            int bodyStart = text.indexOf("\r\n\r\n");
            return new Response(Integer.parseInt(text.split(" ", 3)[1]),
                (bodyStart < 0 ? "" : text.substring(bodyStart + 4)).getBytes(StandardCharsets.UTF_8), "", null);
        }
    }

    private Response postWithJwt(String jwt, byte[] body) throws Exception {
        return send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + PATH))
            .header("Content-Type", PROTOBUF)
            .header("Authorization", "Bearer " + jwt)
            .POST(HttpRequest.BodyPublishers.ofByteArray(body)));
    }

    private static Response send(HttpRequest.Builder builder) throws Exception {
        HttpResponse<byte[]> response = HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
        return new Response(response.statusCode(), response.body(),
            response.headers().firstValue("Content-Type").orElse(""),
            response.headers().firstValue("Retry-After").orElse(null));
    }

    private String jwt(UUID tenantId, String role) {
        return jwtTokenProvider.issueAccessToken(new JwtClaims(UUID.randomUUID(), tenantId, "u@test.com", "U",
            "local", List.of(role), Instant.now().plusSeconds(900)));
    }


    private UUID seedKey(String rawKey, UUID tenantId, String[] scopes, Instant revokedAt) {
        UUID id = UUID.randomUUID();
        superuserJdbc().update("""
            INSERT INTO api_keys (id, tenant_id, name, key_hash, key_prefix, scopes, revoked_at, created_by)
            VALUES (:id, :tenantId, 'otlp', :hash, 'ctg_test', CAST(:scopes AS text[]), :revokedAt, :createdBy)
            """, new MapSqlParameterSource().addValue("id", id).addValue("tenantId", tenantId)
            .addValue("hash", ApiKeyAuthenticator.hash(rawKey))
            .addValue("scopes", "{" + String.join(",", scopes) + "}")
            .addValue("revokedAt", revokedAt == null ? null : Timestamp.from(revokedAt))
            .addValue("createdBy", userA));
        return id;
    }


    /** Reads the topic from the start until {@code expected} records of the tenants arrive, or 20 s pass. */
    private List<ConsumerRecord<String, String>> awaitRecords(int expected, UUID... tenants) {
        return readTopic(Duration.ofSeconds(20), expected, tenants);
    }

    private void assertNoRecord(UUID... tenants) {
        assertThat(readTopic(NO_RECORD_WAIT, Integer.MAX_VALUE, tenants)).isEmpty();
    }

    /**
     * Reads the topic from the start. It fails if the consumer has no partition in 15 s. It always reads to the
     * end offsets that existed at the assignment, so an empty result means that the topic holds no such record.
     */
    private static List<ConsumerRecord<String, String>> readTopic(Duration wait, int stopAt, UUID... tenants) {
        List<String> keys = java.util.Arrays.stream(tenants).map(UUID::toString).toList();
        List<ConsumerRecord<String, String>> found = new ArrayList<>();
        Map<String, Object> config = Map.of(
            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KafkaTestSupport.KAFKA.getBootstrapServers(),
            ConsumerConfig.GROUP_ID_CONFIG, "otlp-it-" + UUID.randomUUID(),
            ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
            ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
            ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(config)) {
            consumer.subscribe(List.of(TOPIC));
            long assignDeadline = System.nanoTime() + ASSIGNMENT_WAIT.toNanos();
            while (consumer.assignment().isEmpty()) {
                assertThat(System.nanoTime()).as("partition assignment within 15 s").isLessThan(assignDeadline);
                collect(consumer.poll(Duration.ofMillis(200)), keys, found);
            }
            Map<TopicPartition, Long> ends = consumer.endOffsets(consumer.assignment());
            boolean untilEnd = stopAt == Integer.MAX_VALUE;
            long deadline = System.nanoTime() + wait.toNanos();
            do {
                collect(consumer.poll(Duration.ofMillis(500)), keys, found);
            } while (System.nanoTime() < deadline && (untilEnd ? !reachedEnds(consumer, ends) : found.size() < stopAt));
            if (!untilEnd) {
                collect(consumer.poll(Duration.ofSeconds(1)), keys, found);
            }
            assertThat(reachedEnds(consumer, ends) || !untilEnd).as("read to the end offsets").isTrue();
        }
        return found;
    }

    private static boolean reachedEnds(KafkaConsumer<String, String> consumer, Map<TopicPartition, Long> ends) {
        return ends.entrySet().stream().allMatch(end -> consumer.position(end.getKey()) >= end.getValue());
    }

    private static void collect(Iterable<ConsumerRecord<String, String>> polled, List<String> keys,
            List<ConsumerRecord<String, String>> found) {
        for (ConsumerRecord<String, String> record : polled) {
            if (keys.contains(record.key())) {
                found.add(record);
            }
        }
    }

    private static void createTopic() throws Exception {
        try (Admin admin = Admin.create(Map.of(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KafkaTestSupport.KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(new NewTopic(TOPIC, 1, (short) 1))).all().get();
        } catch (java.util.concurrent.ExecutionException e) {
            if (!(e.getCause() instanceof TopicExistsException)) {
                throw e;
            }
        }
    }
}

package io.cartogra.topology.infrastructure.kafka;

import io.cartogra.test.KafkaTestSupport;
import io.cartogra.test.PostgresTestSupport;
import io.cartogra.topology.domain.DependencyProtocol;
import io.cartogra.topology.domain.DependencyType;
import io.cartogra.topology.repository.DependencyRepository;
import io.cartogra.topology.repository.GraphNodeRepository;
import io.cartogra.topology.repository.GraphNodeUpsert;
import io.cartogra.topology.repository.SpanIntakeStatsRepository;
import io.cartogra.web.tenant.TenantDb;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.config.ConfigResource;
import org.apache.kafka.common.config.TopicConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import io.cartogra.topology.domain.ObservedDependencyService;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.SpanProcessor;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

@SpringBootTest(properties = "topology.graph-view.refresh-interval=PT1H")
@Import(OtelSpanWorkerIT.SpanCaptureConfig.class)
class OtelSpanWorkerIT {

    private static final String TOPIC = "cartogra.observability.spans";
    private static final String DLQ = TOPIC + ".dlq";

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> PostgresTestSupport.POSTGRES.getJdbcUrl() + "&currentSchema=topology");
        registry.add("spring.datasource.username", () -> PostgresTestSupport.APP_USER);
        registry.add("spring.datasource.password", () -> PostgresTestSupport.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> PostgresTestSupport.OWNER_USER);
        registry.add("spring.flyway.password", () -> PostgresTestSupport.OWNER_PASSWORD);
        registry.add("spring.kafka.bootstrap-servers", KafkaTestSupport.KAFKA::getBootstrapServers);
        registry.add("spring.kafka.consumer.group-id", () -> "otel-span-worker-it-" + UUID.randomUUID());
    }

    @Value("${spring.kafka.bootstrap-servers}")
    String bootstrapServers;

    @Autowired KafkaListenerEndpointRegistry listenerRegistry;
    @Autowired GraphNodeRepository graphNodeRepository;
    @Autowired DependencyRepository dependencyRepository;
    @Autowired NamedParameterJdbcTemplate jdbc;
    @Autowired MeterRegistry meterRegistry;
    @Autowired KafkaAdmin kafkaAdmin;
    @Autowired SpanIntakeStatsRepository spanIntakeStatsRepository;
    @Autowired SpanCaptureConfig.Spans spans;
    @Autowired Tracer tracer;
    @MockitoSpyBean ObservedDependencyService observedDependencyService;

    private KafkaTemplate<String, String> template;
    private UUID tenant;
    private UUID checkout;
    private UUID payments;

    @BeforeEach
    void setUp() {
        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("otelSpanWorker"), 1);
        template = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class)));
        tenant = UUID.randomUUID();
        checkout = addNode("checkout");
        payments = addNode("payments");
    }

    @AfterEach
    void tearDown() {
        template.destroy();
    }

    private UUID addNode(String name) {
        UUID serviceId = UUID.randomUUID();
        graphNodeRepository.upsert(new GraphNodeUpsert(tenant, serviceId, name, null, "STANDARD", "HEALTHY"));
        return serviceId;
    }

    private static String newId(int bytes) {
        return UUID.randomUUID().toString().replace("-", "").substring(0, bytes * 2);
    }

    private void send(String fixture, Map<String, String> vars) throws Exception {
        String json = new String(new ClassPathResource("otel/" + fixture).getInputStream().readAllBytes(),
                StandardCharsets.UTF_8);
        for (var e : vars.entrySet()) {
            json = json.replace(e.getKey(), e.getValue());
        }
        template.send(new ProducerRecord<>(TOPIC, json));
        template.flush();
    }

    private Map<String, String> vars(String trace, String clientSpan, String source, String target) {
        return Map.of("__TENANT__", tenant.toString(), "__TRACE__", trace, "__CLIENT_SPAN__", clientSpan,
                "__SERVER_SPAN__", newId(8), "__SOURCE__", source, "__TARGET__", target);
    }

    private Map<String, String> messagingVars(String source, int kind, String destination, String system) {
        return Map.of("__TENANT__", tenant.toString(), "__TRACE__", newId(16), "__CLIENT_SPAN__", newId(8),
                "__SOURCE__", source, "__KIND__", Integer.toString(kind), "__DESTINATION__", destination,
                "__SYSTEM__", system);
    }

    private Map<String, String> brokerVars(String source, int kind, String destination, String broker) {
        return Map.of("__TENANT__", tenant.toString(), "__TRACE__", newId(16), "__CLIENT_SPAN__", newId(8),
                "__SOURCE__", source, "__KIND__", Integer.toString(kind), "__DESTINATION__", destination,
                "__BROKER__", broker);
    }

    private boolean edgeExists(UUID source, UUID target) {
        return edgeExists(source, target, DependencyProtocol.HTTP);
    }

    private boolean edgeExists(UUID source, UUID target, DependencyProtocol protocol) {
        return dependencyRepository.findByEdgeIdentity(tenant, source, target,
                DependencyType.OBSERVED, protocol).isPresent();
    }

    private long count(String table) {
        Long n = jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE tenant_id = :t",
                new MapSqlParameterSource("t", tenant), Long.class);
        return n == null ? 0 : n;
    }

    private void awaitEdge(UUID source, UUID target) {
        Awaitility.await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(300))
                .until(() -> edgeExists(source, target));
    }

    @Test
    void clientSpanWithPeerServiceCreatesOneObservedEdgeAndReplayIsIdempotent() throws Exception {
        String trace = newId(16);
        send("client-peer-service.json", vars(trace, newId(8), "checkout", "payments"));
        awaitEdge(checkout, payments);

        send("client-peer-service.json", vars(trace, newId(8), "checkout", "payments"));
        send("client-peer-service.json", vars(trace, newId(8), "checkout", "payments"));
        Thread.sleep(2000);

        assertThat(count("dependencies")).isEqualTo(1);
        Long withLastSeen = jdbc.queryForObject(
                "SELECT count(*) FROM dependencies WHERE tenant_id = :t AND last_seen_at IS NOT NULL",
                new MapSqlParameterSource("t", tenant), Long.class);
        assertThat(withLastSeen).isEqualTo(1L);
    }

    @Test
    void ipTargetJoinsWithServerSpanClientFirst() throws Exception {
        String trace = newId(16);
        String clientSpan = newId(8);
        send("client-ip-target.json", vars(trace, clientSpan, "checkout", "payments"));
        Awaitility.await().atMost(Duration.ofSeconds(20)).until(() -> count("pending_span_links") == 1);

        send("server-child.json", vars(trace, clientSpan, "checkout", "payments"));

        awaitEdge(checkout, payments);
        assertThat(count("pending_span_links")).isZero();
        assertThat(count("unresolved_span_services")).isZero();
    }

    @Test
    void ipTargetJoinsWithServerSpanServerFirst() throws Exception {
        String trace = newId(16);
        String clientSpan = newId(8);
        send("server-child.json", vars(trace, clientSpan, "checkout", "payments"));
        Awaitility.await().atMost(Duration.ofSeconds(20)).until(() -> count("pending_span_links") == 1);

        send("client-ip-target.json", vars(trace, clientSpan, "checkout", "payments"));

        awaitEdge(checkout, payments);
        assertThat(count("pending_span_links")).isZero();
    }

    @Test
    void resolvedClientBeforeItsServerInOneRecordParksNothing() throws Exception {
        send("resolved-call-one-record.json", vars(newId(16), newId(8), "checkout", "payments"));

        awaitEdge(checkout, payments);
        assertThat(count("pending_span_links")).isZero();
    }

    @Test
    void parkedServerIsDiscardedWhenItsClientLaterResolvesDirectly() throws Exception {
        String trace = newId(16);
        String clientSpan = newId(8);
        send("server-child.json", vars(trace, clientSpan, "checkout", "payments"));
        Awaitility.await().atMost(Duration.ofSeconds(20)).until(() -> count("pending_span_links") == 1);

        send("client-peer-service.json", vars(trace, clientSpan, "checkout", "payments"));

        Awaitility.await().atMost(Duration.ofSeconds(20)).until(() -> count("pending_span_links") == 0);
        assertThat(edgeExists(checkout, payments)).isTrue();
    }

    @Test
    void unknownPeerServiceIsCountedAndHostIsNot() throws Exception {
        send("client-peer-service.json", vars(newId(16), newId(8), "checkout", "ghost"));
        send("client-peer-service.json", vars(newId(16), newId(8), "checkout", "ghost"));
        send("client-ip-target.json", vars(newId(16), newId(8), "checkout", "payments"));

        Awaitility.await().atMost(Duration.ofSeconds(20)).until(() -> count("pending_span_links") == 3);
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT name, seen_count FROM unresolved_span_services WHERE tenant_id = :t",
                new MapSqlParameterSource("t", tenant));
        assertThat(row).containsEntry("name", "ghost");
        assertThat((Long) row.get("seen_count")).isBetween(1L, 2L);
        assertThat(count("unresolved_span_services")).isEqualTo(1);
    }

    @Test
    void dismissedPeerServiceIsNotRecordedAgain() throws Exception {
        jdbc.update("""
                INSERT INTO unresolved_span_services
                    (tenant_id, name, first_seen_at, last_seen_at, deleted_at, resolution)
                VALUES (:t, 'ghost', now(), now(), now(), 'dismissed')
                """, new MapSqlParameterSource("t", tenant));

        send("client-peer-service.json", vars(newId(16), newId(8), "checkout", "ghost"));

        Awaitility.await().atMost(Duration.ofSeconds(20)).until(() -> count("pending_span_links") == 1);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM unresolved_span_services WHERE tenant_id = :t AND deleted_at IS NULL",
                new MapSqlParameterSource("t", tenant), Long.class)).isZero();
    }

    @Test
    void messagingSpanAndSelfCallCreateNoEdge() throws Exception {
        send("messaging-span.json", vars(newId(16), newId(8), "checkout", "payments"));
        send("client-peer-service.json", vars(newId(16), newId(8), "checkout", "checkout"));
        send("client-peer-service.json", vars(newId(16), newId(8), "payments", "checkout"));

        awaitEdge(payments, checkout);

        assertThat(edgeExists(checkout, payments)).isFalse();
        assertThat(edgeExists(checkout, checkout)).isFalse();
        assertThat(count("dependencies")).isEqualTo(1);
    }

    @Test
    void producerAndConsumersInSeparateRecordsJoinOnDestinationInEitherOrder() throws Exception {
        UUID notifications = addNode("notifications");
        send("messaging-endpoint.json", messagingVars("payments", 5, "orders.paid", "kafka"));
        Awaitility.await().atMost(Duration.ofSeconds(20)).until(() -> count("pending_span_links") == 1);

        send("messaging-endpoint.json", messagingVars("checkout", 4, "orders.paid", "kafka"));
        Awaitility.await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(300))
                .until(() -> edgeExists(checkout, payments, DependencyProtocol.TOPIC));

        send("messaging-endpoint.json", messagingVars("notifications", 5, "orders.paid", "kafka"));
        Awaitility.await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(300))
                .until(() -> edgeExists(checkout, notifications, DependencyProtocol.TOPIC));

        assertThat(edgeExists(payments, notifications, DependencyProtocol.TOPIC)).isFalse();
        assertThat(edgeExists(checkout, payments, DependencyProtocol.KAFKA)).isFalse();
        assertThat(edgeExists(checkout, notifications, DependencyProtocol.KAFKA)).isFalse();
        assertThat(count("pending_span_links")).isEqualTo(3);
    }

    private void seedObserved(UUID source, UUID target, DependencyType type, DependencyProtocol protocol) {
        java.time.Instant now = java.time.Instant.now();
        dependencyRepository.save(new io.cartogra.topology.domain.Dependency(UUID.randomUUID(), tenant, source,
                target, type, protocol, null, now, now, null));
    }

    private long removedEvents() {
        Long n = jdbc.queryForObject("""
                SELECT count(*) FROM outbox WHERE tenant_id = :t AND payload LIKE '%"dependency.removed"%'
                """, new MapSqlParameterSource("t", tenant), Long.class);
        return n == null ? 0 : n;
    }

    private boolean deleted(UUID source, UUID target, String type, String protocol) {
        Long n = jdbc.queryForObject("""
                SELECT count(*) FROM dependencies WHERE tenant_id = :t AND source_service_id = :s
                  AND target_service_id = :d AND dependency_type = :type AND protocol = :p AND deleted_at IS NOT NULL
                """, new MapSqlParameterSource("t", tenant).addValue("s", source).addValue("d", target)
                .addValue("type", type).addValue("p", protocol), Long.class);
        return n != null && n > 0;
    }

    @Test
    void topicJoinRemovesTheOldObservedKafkaTwinOnceAndKeepsOtherEdges() throws Exception {
        UUID gateway = addNode("gateway");
        UUID registry = addNode("registry");
        UUID kafka = addNode("kafka");
        seedObserved(gateway, registry, DependencyType.OBSERVED, DependencyProtocol.KAFKA);
        seedObserved(gateway, kafka, DependencyType.OBSERVED, DependencyProtocol.KAFKA);
        seedObserved(gateway, registry, DependencyType.DECLARED, DependencyProtocol.KAFKA);

        send("messaging-endpoint.json", messagingVars("gateway", 4, "cartogra.platform.audit.recorded", "kafka"));
        send("messaging-endpoint.json", messagingVars("registry", 5, "cartogra.platform.audit.recorded", "kafka"));
        Awaitility.await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(300))
                .until(() -> edgeExists(gateway, registry, DependencyProtocol.TOPIC));

        assertThat(deleted(gateway, registry, "observed", "kafka")).isTrue();
        assertThat(removedEvents()).isEqualTo(1);
        assertThat(edgeExists(gateway, kafka, DependencyProtocol.KAFKA)).isTrue();
        assertThat(deleted(gateway, kafka, "observed", "kafka")).isFalse();
        assertThat(deleted(gateway, registry, "declared", "kafka")).isFalse();
        assertThat(dependencyRepository.findByEdgeIdentity(tenant, gateway, registry, DependencyType.DECLARED,
                DependencyProtocol.KAFKA)).isPresent();

        send("messaging-endpoint.json", messagingVars("gateway", 4, "cartogra.platform.audit.recorded", "kafka"));
        send("messaging-endpoint.json", messagingVars("registry", 5, "cartogra.platform.audit.recorded", "kafka"));
        send("client-peer-service.json", vars(newId(16), newId(8), "checkout", "payments"));
        awaitEdge(checkout, payments);

        assertThat(removedEvents()).isEqualTo(1);
    }

    @Test
    void repeatedSpansKeepOneMessagingRowPerEndpointWithDayLongExpiry() throws Exception {
        send("messaging-endpoint.json", messagingVars("checkout", 4, "orders.paid", "kafka"));
        send("messaging-endpoint.json", messagingVars("Checkout", 4, "orders.paid", "kafka"));
        send("messaging-endpoint.json", messagingVars("checkout", 4, "orders.refunded", "kafka"));
        Awaitility.await().atMost(Duration.ofSeconds(20)).until(() -> count("pending_span_links") == 2);
        Thread.sleep(2000);

        assertThat(count("pending_span_links")).isEqualTo(2);
        Long dayLong = jdbc.queryForObject("""
                SELECT count(*) FROM pending_span_links
                WHERE tenant_id = :t AND expires_at > now() + interval '23 hours'
                """, new MapSqlParameterSource("t", tenant), Long.class);
        assertThat(dayLong).isEqualTo(2L);
    }

    @Test
    void nonKafkaMessagingIsSkipped() throws Exception {
        send("messaging-endpoint.json", messagingVars("checkout", 4, "orders.paid", "rabbitmq"));
        send("messaging-endpoint.json", messagingVars("payments", 5, "orders.paid", "rabbitmq"));
        send("client-peer-service.json", vars(newId(16), newId(8), "payments", "checkout"));

        awaitEdge(payments, checkout);

        assertThat(count("pending_span_links")).isZero();
        assertThat(count("dependencies")).isEqualTo(1);
    }

    @Test
    void dbSpanMatchingACatalogServiceCreatesDbEdgeAndUnmatchedDbLeavesNoTrace() throws Exception {
        UUID ledgerDb = addNode("ledger-db");
        send("db-client.json", vars(newId(16), newId(8), "payments", "app"));
        send("db-client.json", vars(newId(16), newId(8), "payments", "ledger-db"));

        Awaitility.await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(300))
                .until(() -> edgeExists(payments, ledgerDb, DependencyProtocol.DB));

        assertThat(count("dependencies")).isEqualTo(1);
        assertThat(count("pending_span_links")).isZero();
        assertThat(count("unresolved_span_services")).isZero();
    }

    @Test
    void kafkaClientsGetAnEdgeToTheBrokerAndUnknownBrokersAreDropped() throws Exception {
        UUID kafka = addNode("kafka");
        double before = meterRegistry.counter("cartogra.spans.skipped", "reason", "unresolved_broker").count();

        send("messaging-broker.json", brokerVars("checkout", 4, "t1", "kafka.cartogra.svc.cluster.local:9092"));
        send("messaging-broker.json", brokerVars("payments", 5, "t2", "broker-x:9092"));

        Awaitility.await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(300))
                .until(() -> edgeExists(checkout, kafka, DependencyProtocol.KAFKA));
        Awaitility.await().atMost(Duration.ofSeconds(20)).until(() -> meterRegistry
                .counter("cartogra.spans.skipped", "reason", "unresolved_broker").count() > before);

        assertThat(edgeExists(payments, kafka, DependencyProtocol.KAFKA)).isFalse();
        assertThat(count("dependencies")).isEqualTo(1);
        assertThat(count("unresolved_span_services")).isZero();
    }

    @Test
    void workerExportsNoSpansAndStillWritesEdges() throws Exception {
        String trace = newId(16);
        String parentSpan = newId(8);
        doAnswer(invocation -> {
            Span child = tracer.nextSpan().name("worker-child").start();
            try (Tracer.SpanInScope _ = tracer.withSpan(child)) {
                return invocation.callRealMethod();
            } finally {
                child.end();
            }
        }).when(observedDependencyService).ingest(any(), any());

        String json = new String(new ClassPathResource("otel/client-peer-service.json").getInputStream()
                .readAllBytes(), StandardCharsets.UTF_8);
        for (var e : vars(trace, newId(8), "checkout", "payments").entrySet()) {
            json = json.replace(e.getKey(), e.getValue());
        }
        var record = new ProducerRecord<String, String>(TOPIC, json);
        record.headers().add("traceparent",
                ("00-" + trace + "-" + parentSpan + "-01").getBytes(StandardCharsets.UTF_8));
        template.send(record);
        template.flush();

        awaitEdge(checkout, payments);

        Span control = tracer.nextSpan().name("control").start();
        control.end();
        Awaitility.await().atMost(Duration.ofSeconds(10))
                .until(() -> spans.list().stream().anyMatch(s -> s.getName().equals("control")));
        assertThat(spans.list()).extracting(SpanData::getTraceId).doesNotContain(trace);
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

    @Test
    void spanTopicsCarryShortRetention() throws Exception {
        try (var admin = AdminClient.create(kafkaAdmin.getConfigurationProperties())) {
            assertThat(config(admin, "cartogra.observability.spans", TopicConfig.RETENTION_MS_CONFIG))
                    .isEqualTo("3600000");
            assertThat(config(admin, "cartogra.observability.spans", TopicConfig.SEGMENT_MS_CONFIG))
                    .isEqualTo("3600000");
            assertThat(config(admin, "cartogra.observability.spans.dlq", TopicConfig.RETENTION_MS_CONFIG))
                    .isEqualTo("259200000");
        }
    }

    private static String config(AdminClient admin, String topic, String key) throws Exception {
        var resource = new ConfigResource(ConfigResource.Type.TOPIC, topic);
        return admin.describeConfigs(List.of(resource)).all().get().get(resource).get(key).value();
    }

    @Test
    void batchWithoutTenantIsDeadLetteredWithReasonAndWritesNothing() throws Exception {
        String trace = newId(16);
        double before = meterRegistry.counter("cartogra.spans.quarantined", "reason", "tenant_missing").count();

        send("no-tenant.json", vars(trace, newId(8), "checkout", "payments"));

        try (var consumer = dlqConsumer()) {
            ConsumerRecord<String, String> dead = pollFor(consumer, trace);
            assertThat(dead).isNotNull();
            Header message = dead.headers().lastHeader("kafka_dlt-exception-message");
            assertThat(new String(message.value(), StandardCharsets.UTF_8)).contains("TENANT_MISSING");
        }
        assertThat(count("dependencies")).isZero();
        assertThat(meterRegistry.counter("cartogra.spans.quarantined", "reason", "tenant_missing").count())
                .isGreaterThan(before);
        assertThat(lastSpanAt(tenant)).isEmpty();
    }

    @Test
    void validResourceIsIngestedEvenWhenAnotherResourceInTheRecordIsQuarantined() throws Exception {
        String trace = newId(16);

        send("mixed-tenants.json", vars(trace, newId(8), "checkout", "payments"));

        awaitEdge(checkout, payments);
        try (var consumer = dlqConsumer()) {
            ConsumerRecord<String, String> dead = pollFor(consumer, trace);
            assertThat(dead).isNotNull();
        }
    }

    @Test
    void unknownTenantIsDeadLettered() throws Exception {
        String trace = newId(16);
        UUID unknownTenant = UUID.randomUUID();
        double before = meterRegistry.counter("cartogra.spans.quarantined", "reason", "tenant_unknown").count();
        var vars = new java.util.HashMap<>(vars(trace, newId(8), "checkout", "payments"));
        vars.put("__TENANT__", unknownTenant.toString());

        send("client-peer-service.json", vars);

        try (var consumer = dlqConsumer()) {
            ConsumerRecord<String, String> dead = pollFor(consumer, trace);
            assertThat(dead).isNotNull();
            assertThat(new String(dead.headers().lastHeader("kafka_dlt-exception-message").value(),
                    StandardCharsets.UTF_8)).contains("TENANT_UNKNOWN");
        }
        assertThat(meterRegistry.counter("cartogra.spans.quarantined", "reason", "tenant_unknown").count())
                .isGreaterThan(before);
        assertThat(lastSpanAt(unknownTenant)).isPresent();
    }

    private java.util.Optional<java.time.Instant> lastSpanAt(UUID tenantId) {
        return TenantDb.asSystem(() -> spanIntakeStatsRepository.find(tenantId));
    }

    private KafkaConsumer<String, String> dlqConsumer() {
        var consumer = new KafkaConsumer<String, String>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ConsumerConfig.GROUP_ID_CONFIG, "dlq-reader-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class));
        consumer.subscribe(List.of(DLQ));
        return consumer;
    }

    private ConsumerRecord<String, String> pollFor(KafkaConsumer<String, String> consumer, String needle) {
        long deadline = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < deadline) {
            for (ConsumerRecord<String, String> r : consumer.poll(Duration.ofMillis(500))) {
                if (r.value() != null && r.value().contains(needle)) {
                    return r;
                }
            }
        }
        return null;
    }
}

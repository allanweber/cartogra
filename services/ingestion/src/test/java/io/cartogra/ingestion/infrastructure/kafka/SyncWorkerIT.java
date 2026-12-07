package io.cartogra.ingestion.infrastructure.kafka;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import io.cartogra.common.event.EventEnvelope;
import io.cartogra.common.event.SyncCommandPayload;
import io.cartogra.ingestion.domain.ScmConnection;
import io.cartogra.ingestion.repository.ScmConnectionRepository;
import io.cartogra.test.KafkaTestSupport;
import io.cartogra.test.PostgresTestSupport;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest
class SyncWorkerIT {

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        PostgresTestSupport.POSTGRES.start();
        registry.add("spring.datasource.url",
                () -> PostgresTestSupport.POSTGRES.getJdbcUrl() + "&currentSchema=ingestion");
        registry.add("spring.datasource.username", () -> PostgresTestSupport.APP_USER);
        registry.add("spring.datasource.password", () -> PostgresTestSupport.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> PostgresTestSupport.OWNER_USER);
        registry.add("spring.flyway.password", () -> PostgresTestSupport.OWNER_PASSWORD);
        registry.add("spring.flyway.schemas", () -> "ingestion");
        registry.add("spring.flyway.default-schema", () -> "ingestion");
        registry.add("spring.kafka.bootstrap-servers", KafkaTestSupport.KAFKA::getBootstrapServers);
    }

    @Value("${spring.kafka.bootstrap-servers}")
    String bootstrapServers;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    ScmConnectionRepository scmConnectionRepository;

    @Test
    void syncCommand_githubProvider_completesJob() throws Exception {
        UUID tenantId = UUID.randomUUID();
        UUID connectionId = UUID.randomUUID();

        wireMock.stubFor(get(urlPathMatching("/user/repos.*"))
                .willReturn(okJson("""
                        [{"id":1,"name":"api","full_name":"halcyon/api","owner":{"login":"halcyon"},"default_branch":"main","archived":false}]
                        """)));
        wireMock.stubFor(get(urlPathMatching("/repos/halcyon/api/contents/.*"))
                .willReturn(notFound()));

        String config = objectMapper.writeValueAsString(Map.of(
                "token", "test-token", "org", "halcyon", "apiBaseUrl", wireMock.baseUrl()));
        var now = java.time.Instant.now();
        scmConnectionRepository.save(new ScmConnection(
                connectionId, tenantId, "github", config,
                false, 15, null, null, null, null, false,
                now, now, null));

        var payload = new SyncCommandPayload(connectionId, tenantId, "github");
        var envelope = EventEnvelope.of("sync.command", connectionId, tenantId, 1, payload);
        String json = objectMapper.writeValueAsString(envelope);

        var producerFactory = new DefaultKafkaProducerFactory<String, String>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class
        ));
        var template = new KafkaTemplate<>(producerFactory);
        template.send(new ProducerRecord<>("cartogra.registry.sync.command",
                connectionId.toString(), json));
        template.flush();

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                wireMock.verify(getRequestedFor(urlPathMatching("/user/repos.*")))
        );
    }

    @Autowired
    io.cartogra.ingestion.domain.SyncExecutionService syncExecutionService;

    @Autowired
    io.cartogra.ingestion.repository.MonorepoServiceRepository monorepoServiceRepository;

    @Test
    void monorepoEmitsOneServiceOwnerAndSpecPerFolder() throws Exception {
        UUID tenantId = UUID.randomUUID();
        UUID connectionId = UUID.randomUUID();
        String org = "mono-org-" + UUID.randomUUID().toString().substring(0, 8);
        String repo = org + "/platform";
        monorepoServiceRepository.replaceAll(tenantId, java.util.List.of(
                new io.cartogra.ingestion.domain.MonorepoService(
                        repo, "services/registry", "registry", "docs/api/registry.openapi.yaml"),
                new io.cartogra.ingestion.domain.MonorepoService(repo, "frontend", "web", null)));

        wireMock.stubFor(get(urlPathMatching("/user/repos.*")).willReturn(okJson("""
                [{"id":1,"name":"platform","full_name":"%s","owner":{"login":"%s"},"default_branch":"main","archived":false}]
                """.formatted(repo, org))));
        wireMock.stubFor(get(urlPathMatching("/repos/" + repo + "/commits.*")).willReturn(okJson("[]")));
        wireMock.stubFor(get(urlPathMatching("/repos/" + repo + "/contents/.*")).atPriority(10)
                .willReturn(notFound()));
        wireMock.stubFor(get(urlPathMatching("/repos/" + repo + "/contents/CODEOWNERS")).willReturn(okJson(
                fileJson("* @halcyon/platform\n/services/registry/ @halcyon/core\n/frontend/ @halcyon/web\n"))));
        wireMock.stubFor(get(urlPathMatching("/repos/" + repo + "/contents/services(%2F|/)registry(%2F|/)pom\\.xml"))
                .willReturn(okJson(fileJson("<project/>"))));
        wireMock.stubFor(get(urlPathMatching("/repos/" + repo + "/contents/frontend(%2F|/)package\\.json"))
                .willReturn(okJson(fileJson("{}"))));
        wireMock.stubFor(get(urlPathMatching(
                        "/repos/" + repo + "/contents/docs(%2F|/)api(%2F|/)registry\\.openapi\\.yaml"))
                .willReturn(okJson(fileJson("openapi: 3.0.3\ninfo: {title: registry, version: 1.0.0}\n"))));

        String config = objectMapper.writeValueAsString(Map.of(
                "token", "test-token", "org", org, "apiBaseUrl", wireMock.baseUrl()));
        var now = java.time.Instant.now();
        scmConnectionRepository.save(new ScmConnection(
                connectionId, tenantId, "github", config,
                false, 15, null, null, null, null, false,
                now, now, null));

        syncExecutionService.execute(new SyncCommandPayload(connectionId, tenantId, "github"));

        var services = poll("cartogra.ingestion.service.changed", tenantId, 2);
        assertThat(services).extracting(n -> n.get("payload").get("externalId").stringValue())
                .containsExactlyInAnyOrder(repo + "#services/registry", repo + "#frontend");
        var registry = services.stream()
                .filter(n -> n.get("payload").get("name").stringValue().equals("registry")).findFirst().orElseThrow();
        assertThat(registry.get("payload").get("techStack").get(0).stringValue()).isEqualTo("java");
        assertThat(registry.get("payload").get("repositoryUrl")).isNotNull();

        var owners = poll("cartogra.ingestion.ownership.resolved", tenantId, 2);
        assertThat(owners).extracting(n -> n.get("payload").get("repositoryFullName").stringValue())
                .containsExactlyInAnyOrder(repo + "#services/registry", repo + "#frontend");
        for (var owner : owners) {
            String expected = owner.get("payload").get("repositoryFullName").stringValue().endsWith("registry")
                    ? "core" : "web";
            assertThat(owner.get("payload").get("ownerTeams").get(0).stringValue()).isEqualTo(expected);
        }

        var specs = poll("cartogra.ingestion.spec.discovered", tenantId, 1);
        assertThat(specs.getFirst().get("payload").get("repositoryFullName").stringValue())
                .isEqualTo(repo + "#services/registry");
        assertThat(specs.getFirst().get("payload").get("filePath").stringValue())
                .isEqualTo("docs/api/registry.openapi.yaml");
    }

    private static String fileJson(String content) {
        return "{\"content\":\"" + java.util.Base64.getEncoder().encodeToString(
                content.getBytes(java.nio.charset.StandardCharsets.UTF_8)) + "\\n\",\"encoding\":\"base64\"}";
    }

    private java.util.List<tools.jackson.databind.JsonNode> poll(String topic, UUID tenantId, int expected) {
        java.util.List<tools.jackson.databind.JsonNode> found = new java.util.ArrayList<>();
        try (var consumer = new org.apache.kafka.clients.consumer.KafkaConsumer<String, String>(Map.of(
                org.apache.kafka.clients.consumer.ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                org.apache.kafka.clients.consumer.ConsumerConfig.GROUP_ID_CONFIG, "mono-it-" + UUID.randomUUID(),
                org.apache.kafka.clients.consumer.ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                org.apache.kafka.clients.consumer.ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG,
                org.apache.kafka.common.serialization.StringDeserializer.class,
                org.apache.kafka.clients.consumer.ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG,
                org.apache.kafka.common.serialization.StringDeserializer.class))) {
            consumer.subscribe(java.util.List.of(topic));
            long deadline = System.currentTimeMillis() + 15_000;
            while (System.currentTimeMillis() < deadline && found.size() < expected) {
                consumer.poll(Duration.ofMillis(500)).forEach(r -> {
                    if (r.value().contains(tenantId.toString())) {
                        found.add(objectMapper.readTree(r.value()));
                    }
                });
            }
        }
        org.assertj.core.api.Assertions.assertThat(found).hasSize(expected);
        return found;
    }
}

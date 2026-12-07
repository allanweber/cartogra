package io.cartogra.registry;

import io.cartogra.web.security.InternalTokens;
import io.cartogra.common.event.EventEnvelope;
import io.cartogra.registry.domain.event.OwnershipResolvedPayload;
import io.cartogra.test.KafkaTestSupport;
import io.cartogra.test.PostgresTestSupport;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CodeownersFlowIT {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrapServers;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private KafkaListenerEndpointRegistry kafkaListenerEndpointRegistry;

    @Autowired
    private NamedParameterJdbcTemplate jdbcTemplate;

    private void seedTenant(UUID tenantId) {
        jdbcTemplate.update("""
            INSERT INTO tenants (tenant_id, name, slug, plan_id)
            SELECT :tenantId, 'Test Tenant', 'test-tenant-' || :tenantId, (SELECT id FROM billing_plans WHERE slug = 'free')
            WHERE NOT EXISTS (SELECT 1 FROM tenants WHERE tenant_id = :tenantId)
            """,
            new MapSqlParameterSource().addValue("tenantId", tenantId));
    }

    @BeforeEach
    void waitForConsumerAssignment() throws InterruptedException {
        for (MessageListenerContainer container : kafkaListenerEndpointRegistry.getListenerContainers()) {
            ContainerTestUtils.waitForAssignment(container, 1);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> PostgresTestSupport.POSTGRES.getJdbcUrl() + "&currentSchema=registry");
        registry.add("spring.datasource.username", () -> PostgresTestSupport.APP_USER);
        registry.add("spring.datasource.password", () -> PostgresTestSupport.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> PostgresTestSupport.OWNER_USER);
        registry.add("spring.flyway.password", () -> PostgresTestSupport.OWNER_PASSWORD);
        registry.add("spring.kafka.bootstrap-servers", KafkaTestSupport.KAFKA::getBootstrapServers);
    }

    @Test
    void ownershipResolvedAutoAssignsTeamToService() throws Exception {
        UUID tenantId = UUID.randomUUID();
        seedTenant(tenantId);

        // Create team
        HttpResponse<String> teamResp = HTTP.send(
                post("/api/v1/registry/teams", """
                        {"name":"Platform Team"}""", tenantId),
                HttpResponse.BodyHandlers.ofString());
        assertThat(teamResp.statusCode()).isEqualTo(201);
        String teamId = objectMapper.readTree(teamResp.body()).get("data").get("id").stringValue();

        // Create service with a repositoryUrl that contains the full path
        HttpResponse<String> svcResp = HTTP.send(
                post("/api/v1/registry/services", """
                        {"name":"codeowners-test-svc","repositoryUrl":"https://github.com/halcyon/platform-api"}""", tenantId),
                HttpResponse.BodyHandlers.ofString());
        assertThat(svcResp.statusCode()).isEqualTo(201);
        String serviceId = objectMapper.readTree(svcResp.body()).get("data").get("id").stringValue();

        // Verify service has no team yet
        JsonNode svcData = objectMapper.readTree(
                HTTP.send(get("/api/v1/registry/services/" + serviceId, tenantId), HttpResponse.BodyHandlers.ofString()).body())
                .get("data");
        JsonNode initialTeamId = svcData.get("teamId");
        assertThat(initialTeamId == null || initialTeamId.isNull()).isTrue();

        // Publish the ownership.resolved event GitHubProvider emits for "* @halcyon/platform-team @alice"
        var payload = new OwnershipResolvedPayload(
                tenantId, UUID.randomUUID(), "halcyon/platform-api",
                List.of("platform-team"), Map.of("*", List.of("@halcyon/platform-team", "@alice")));
        var envelope = EventEnvelope.of("ownership.resolved", UUID.fromString(serviceId), tenantId, 1, payload);
        String json = objectMapper.writeValueAsString(envelope);

        var producerFactory = new DefaultKafkaProducerFactory<String, String>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class));
        var template = new KafkaTemplate<>(producerFactory);
        template.send(new ProducerRecord<>("cartogra.ingestion.ownership.resolved", "halcyon/platform-api", json));
        template.flush();

        // Wait for consumer to process and assert teamId is set
        Awaitility.await()
                .atMost(Duration.ofSeconds(15))
                .pollInterval(Duration.ofMillis(300))
                .untilAsserted(() -> {
                    HttpResponse<String> check = HTTP.send(
                            get("/api/v1/registry/services/" + serviceId, tenantId),
                            HttpResponse.BodyHandlers.ofString());
                    assertThat(check.statusCode()).isEqualTo(200);
                    JsonNode updated = objectMapper.readTree(check.body()).get("data");
                    assertThat(updated.get("teamId")).isNotNull();
                    assertThat(updated.get("teamId").stringValue()).isEqualTo(teamId);
                });
    }

    private HttpRequest post(String path, String body, UUID tenantId) {
        return HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header("X-Tenant-Id", tenantId.toString())
                .header(InternalTokens.HEADER, InternalTokens.token("registry", tenantId, null, "ADMIN"))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
    }

    private HttpRequest get(String path, UUID tenantId) {
        return HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .header("X-Tenant-Id", tenantId.toString())
                .header(InternalTokens.HEADER, InternalTokens.token("registry", tenantId, null, ""))
                .GET()
                .build();
    }
}

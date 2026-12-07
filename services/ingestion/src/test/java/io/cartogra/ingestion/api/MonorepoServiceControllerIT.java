package io.cartogra.ingestion.api;

import io.cartogra.ingestion.infrastructure.kafka.SyncCommandConsumer;
import io.cartogra.test.KafkaTestSupport;
import io.cartogra.test.PostgresTestSupport;
import io.cartogra.web.audit.KafkaAuditEventAdapter;
import io.cartogra.web.security.InternalTokens;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MonorepoServiceControllerIT {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @MockitoBean
    SyncCommandConsumer syncCommandConsumer;

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> PostgresTestSupport.POSTGRES.getJdbcUrl() + "&currentSchema=ingestion");
        registry.add("spring.datasource.username", () -> PostgresTestSupport.APP_USER);
        registry.add("spring.datasource.password", () -> PostgresTestSupport.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> PostgresTestSupport.OWNER_USER);
        registry.add("spring.flyway.password", () -> PostgresTestSupport.OWNER_PASSWORD);
        registry.add("spring.kafka.bootstrap-servers", KafkaTestSupport.KAFKA::getBootstrapServers);
    }

    @LocalServerPort
    int port;

    @Autowired
    ObjectMapper objectMapper;

    private static final String ROWS = """
            {"services":[
              {"repository":"halcyon/platform","folder":"services/registry","serviceName":"registry","specPath":"docs/api/registry.openapi.yaml"},
              {"repository":"halcyon/platform","folder":"frontend","serviceName":"web","specPath":null}]}
            """;

    @Test
    void savesReturnsAndValidatesTheRows() throws Exception {
        UUID tenantId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        assertThat(objectMapper.readTree(send("GET", tenantId, userId, "VIEWER", null).body())
                .get("data").get("services").size()).isZero();
        assertThat(send("PUT", tenantId, userId, "GUEST", ROWS).statusCode()).isEqualTo(403);

        try (var consumer = new KafkaConsumer<String, String>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KafkaTestSupport.KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "monorepo-services-it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"),
                new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(KafkaAuditEventAdapter.TOPIC));

            HttpResponse<String> put = send("PUT", tenantId, userId, "ADMIN", ROWS);
            assertThat(put.statusCode()).isEqualTo(200);

            JsonNode services = objectMapper.readTree(send("GET", tenantId, userId, "VIEWER", null).body())
                    .get("data").get("services");
            assertThat(services.size()).isEqualTo(2);
            assertThat(services.get(0).get("repository").stringValue()).isEqualTo("halcyon/platform");
            assertThat(services.get(0).get("folder").stringValue()).isEqualTo("services/registry");
            assertThat(services.get(0).get("serviceName").stringValue()).isEqualTo("registry");
            assertThat(services.get(0).get("specPath").stringValue()).isEqualTo("docs/api/registry.openapi.yaml");
            assertThat(services.get(1).get("specPath").isNull()).isTrue();

            JsonNode replaced = objectMapper.readTree(send("PUT", tenantId, userId, "ADMIN",
                    "{\"services\":[{\"repository\":\"halcyon/platform\",\"folder\":\"frontend\","
                            + "\"serviceName\":\"web\"}]}").body()).get("data").get("services");
            assertThat(replaced.size()).isEqualTo(1);
            assertThat(objectMapper.readTree(send("GET", tenantId, userId, "VIEWER", null).body())
                    .get("data").get("services").size()).isEqualTo(1);

            List<String> events = new ArrayList<>();
            long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
            while (System.nanoTime() < deadline && events.size() < 2) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(300))) {
                    if (record.value().contains(tenantId.toString()) && record.value().contains("monorepo_services")) {
                        events.add(record.value());
                    }
                }
            }
            assertThat(events).hasSize(2);
            JsonNode event = objectMapper.readTree(events.getFirst()).get("payload");
            assertThat(event.get("entityType").stringValue()).isEqualTo("monorepo_services");
            assertThat(event.get("action").stringValue()).isEqualTo("updated");
            assertThat(event.get("actorId").stringValue()).isEqualTo(userId.toString());
        }

        HttpResponse<String> invalid = send("PUT", tenantId, userId, "ADMIN", """
                {"services":[
                  {"repository":"halcyon/platform","folder":"a","serviceName":"registry"},
                  {"repository":"halcyon/platform","folder":"../b","serviceName":"Registry"}]}
                """);
        assertThat(invalid.statusCode()).isEqualTo(400);
        JsonNode error = objectMapper.readTree(invalid.body()).get("error");
        assertThat(error.get("code").stringValue()).isEqualTo("VALIDATION_ERROR");
        assertThat(error.get("details").get("services[1].folder").stringValue()).isEqualTo("must not contain '..'");
        assertThat(error.get("details").get("services[1].serviceName").stringValue()).isEqualTo("is a duplicate");
        assertThat(objectMapper.readTree(send("GET", tenantId, userId, "VIEWER", null).body())
                .get("data").get("services").size()).isEqualTo(1);
    }

    private HttpResponse<String> send(String method, UUID tenantId, UUID userId, String role, String body)
            throws Exception {
        return HTTP.send(HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/v1/ingestion/monorepo-services"))
                .header("Content-Type", "application/json")
                .header("X-Tenant-Id", tenantId.toString())
                .header(InternalTokens.HEADER, InternalTokens.token("ingestion", tenantId, userId, role))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }
}

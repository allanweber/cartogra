package io.cartogra.topology.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.cartogra.test.KafkaTestSupport;
import io.cartogra.test.PostgresTestSupport;
import io.cartogra.topology.domain.DependencyProtocol;
import io.cartogra.topology.repository.DependencyRepository;
import io.cartogra.topology.repository.SpanIntakeStatsRepository;
import io.cartogra.topology.repository.UnresolvedSpanServiceRepository;
import io.cartogra.web.security.InternalTokens;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "topology.graph-view.refresh-interval=PT1H",
        "topology.drift.sweep-interval=PT1H"})
class SpanIntakeStatusControllerIT {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> PostgresTestSupport.POSTGRES.getJdbcUrl() + "&currentSchema=topology");
        registry.add("spring.datasource.username", () -> PostgresTestSupport.APP_USER);
        registry.add("spring.datasource.password", () -> PostgresTestSupport.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> PostgresTestSupport.OWNER_USER);
        registry.add("spring.flyway.password", () -> PostgresTestSupport.OWNER_PASSWORD);
        registry.add("spring.kafka.bootstrap-servers", KafkaTestSupport.KAFKA::getBootstrapServers);
        registry.add("spring.kafka.consumer.group-id", () -> "span-intake-status-it-" + UUID.randomUUID());
    }

    @LocalServerPort
    private int port;

    @Autowired private ObjectMapper objectMapper;
    @Autowired private DependencyRepository dependencies;
    @Autowired private UnresolvedSpanServiceRepository unresolved;
    @Autowired private SpanIntakeStatsRepository stats;

    private HttpResponse<String> get(UUID tenantId, String role) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/v1/topology/span-intake/status"))
                .header("X-Tenant-Id", tenantId.toString())
                .header(InternalTokens.HEADER, InternalTokens.token("topology", tenantId, UUID.randomUUID(), role))
                .GET().build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void returnsLastSpanAndCounts() throws Exception {
        UUID tenant = UUID.randomUUID();
        Instant lastSpan = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        UUID toDelete = null;
        for (int i = 0; i < 4; i++) {
            var up = dependencies.upsertObserved(tenant, UUID.randomUUID(), UUID.randomUUID(),
                    DependencyProtocol.HTTP, lastSpan);
            if (i == 0) {
                toDelete = up.edge().id();
            }
        }
        dependencies.softDelete(tenant, toDelete);
        unresolved.record(tenant, "open-one", lastSpan, 100);
        unresolved.record(tenant, "open-two", lastSpan, 100);
        unresolved.record(tenant, "dismissed-one", lastSpan, 100);
        UUID dismissedId = unresolved.findActive(tenant, 10, 0).stream()
                .filter(r -> r.name().equals("dismissed-one")).findFirst().orElseThrow().id();
        unresolved.dismiss(tenant, dismissedId, null, lastSpan);
        stats.touch(tenant, lastSpan);

        HttpResponse<String> resp = get(tenant, "GUEST");

        assertThat(resp.statusCode()).isEqualTo(200);
        JsonNode data = objectMapper.readTree(resp.body()).get("data");
        assertThat(Instant.parse(data.get("lastSpanAt").stringValue())).isEqualTo(lastSpan);
        assertThat(data.get("observedEdgeCount").longValue()).isEqualTo(3);
        assertThat(data.get("unresolvedServiceCount").longValue()).isEqualTo(2);
    }

    @Test
    void aTenantWithoutSpansGetsNullAndZeros() throws Exception {
        HttpResponse<String> resp = get(UUID.randomUUID(), "MEMBER");

        assertThat(resp.statusCode()).isEqualTo(200);
        JsonNode data = objectMapper.readTree(resp.body()).get("data");
        assertThat(data.get("lastSpanAt").isNull()).isTrue();
        assertThat(data.get("observedEdgeCount").longValue()).isZero();
        assertThat(data.get("unresolvedServiceCount").longValue()).isZero();
    }
}

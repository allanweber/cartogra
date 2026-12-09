package io.cartogra.registry;

import io.cartogra.web.security.InternalTokens;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.cartogra.registry.infrastructure.kafka.ServiceLifecycleEventProducer;
import io.cartogra.registry.infrastructure.kafka.TeamLifecycleEventProducer;
import io.cartogra.test.PostgresTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ServiceFilterIT {

    @MockitoBean
    ServiceLifecycleEventProducer eventProducer;

    @MockitoBean
    TeamLifecycleEventProducer teamEventProducer;

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final UUID TENANT = UUID.randomUUID();

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> PostgresTestSupport.POSTGRES.getJdbcUrl() + "&currentSchema=registry");
        registry.add("spring.datasource.username", () -> PostgresTestSupport.APP_USER);
        registry.add("spring.datasource.password", () -> PostgresTestSupport.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> PostgresTestSupport.OWNER_USER);
        registry.add("spring.flyway.password", () -> PostgresTestSupport.OWNER_PASSWORD);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private NamedParameterJdbcTemplate jdbcTemplate;

    @BeforeEach
    void seedTenant() {
        jdbcTemplate.update("""
            INSERT INTO tenants (tenant_id, name, slug, plan_id)
            SELECT :tenantId, 'Test Tenant', 'test-tenant-' || :tenantId, (SELECT id FROM billing_plans WHERE slug = 'free')
            WHERE NOT EXISTS (SELECT 1 FROM tenants WHERE tenant_id = :tenantId)
            """,
            new MapSqlParameterSource().addValue("tenantId", TENANT));
    }

    @Test
    void filterByTeamId() throws Exception {
        HttpResponse<String> teamResp = HTTP.send(
                postAdmin("/api/v1/registry/teams", """
                        {"name":"filter-owner-team"}"""), HttpResponse.BodyHandlers.ofString());
        String teamId = MAPPER.readTree(teamResp.body()).get("data").get("id").asString();

        HttpResponse<String> owned = HTTP.send(
                post("/api/v1/registry/services", String.format("""
                        {"name":"filter-owned-svc","teamId":"%s"}""", teamId)),
                HttpResponse.BodyHandlers.ofString());
        assertThat(owned.statusCode()).isEqualTo(201);
        String ownedId = MAPPER.readTree(owned.body()).get("data").get("id").asString();

        HTTP.send(post("/api/v1/registry/services", """
                {"name":"filter-unowned-svc"}"""), HttpResponse.BodyHandlers.ofString());

        HttpResponse<String> filtered = HTTP.send(
                get("/api/v1/registry/services?teamId=" + teamId + "&limit=50"), HttpResponse.BodyHandlers.ofString());
        assertThat(filtered.statusCode()).isEqualTo(200);
        JsonNode items = MAPPER.readTree(filtered.body()).get("data").get("items");
        boolean found = false;
        for (JsonNode item : items) {
            assertThat(item.get("teamId").asString()).isEqualTo(teamId);
            if (ownedId.equals(item.get("id").asString())) found = true;
        }
        assertThat(found).as("owned service should appear in teamId-filtered results").isTrue();
    }

    @Test
    void filterByHealthStatus() throws Exception {
        HttpResponse<String> created = HTTP.send(
                post("/api/v1/registry/services", """
                        {"name":"filter-health-svc"}"""), HttpResponse.BodyHandlers.ofString());
        String svcId = MAPPER.readTree(created.body()).get("data").get("id").asString();

        HTTP.send(put("/api/v1/registry/services/" + svcId, """
                        {"name":"filter-health-svc","healthStatus":"HEALTHY"}"""),
                HttpResponse.BodyHandlers.ofString());

        HttpResponse<String> filtered = HTTP.send(
                get("/api/v1/registry/services?health=healthy&limit=50"), HttpResponse.BodyHandlers.ofString());
        assertThat(filtered.statusCode()).isEqualTo(200);
        JsonNode items = MAPPER.readTree(filtered.body()).get("data").get("items");
        boolean found = false;
        for (JsonNode item : items) {
            if (svcId.equals(item.get("id").asString())) {
                found = true;
                break;
            }
        }
        assertThat(found).as("service updated to healthy should appear in health=healthy results").isTrue();
    }

    @Test
    void filterByUnknownIncludesNewServicesAndDegradedDoesNot() throws Exception {
        HttpResponse<String> created = HTTP.send(
                post("/api/v1/registry/services", """
                        {"name":"filter-unknown-svc"}"""), HttpResponse.BodyHandlers.ofString());
        assertThat(created.statusCode()).isEqualTo(201);
        String svcId = MAPPER.readTree(created.body()).get("data").get("id").asString();

        assertThat(idsForHealth("unknown")).as("a new service has UNKNOWN health").contains(svcId);
        assertThat(idsForHealth("degraded")).as("UNKNOWN is not DEGRADED").doesNotContain(svcId);
    }

    private List<String> idsForHealth(String health) throws Exception {
        HttpResponse<String> filtered = HTTP.send(
                get("/api/v1/registry/services?health=" + health + "&limit=100"), HttpResponse.BodyHandlers.ofString());
        assertThat(filtered.statusCode()).isEqualTo(200);
        List<String> ids = new ArrayList<>();
        for (JsonNode item : MAPPER.readTree(filtered.body()).get("data").get("items")) {
            ids.add(item.get("id").asString());
        }
        return ids;
    }

    @Test
    void filterByTechStack() throws Exception {
        HttpResponse<String> created = HTTP.send(
                post("/api/v1/registry/services", """
                        {"name":"filter-techstack-svc","techStack":["golang"]}"""),
                HttpResponse.BodyHandlers.ofString());
        assertThat(created.statusCode()).isEqualTo(201);
        String svcId = MAPPER.readTree(created.body()).get("data").get("id").asString();

        HttpResponse<String> filtered = HTTP.send(
                get("/api/v1/registry/services?techStack=golang&limit=50"), HttpResponse.BodyHandlers.ofString());
        assertThat(filtered.statusCode()).isEqualTo(200);
        JsonNode items = MAPPER.readTree(filtered.body()).get("data").get("items");
        boolean found = false;
        for (JsonNode item : items) {
            if (svcId.equals(item.get("id").asString())) {
                found = true;
                break;
            }
        }
        assertThat(found).as("service with golang tech stack should appear in techStack=golang results").isTrue();
    }

    @Test
    void techStacksEndpoint() throws Exception {
        HTTP.send(post("/api/v1/registry/services", """
                {"name":"ts-endpoint-svc","techStack":["rust","wasm"]}"""),
                HttpResponse.BodyHandlers.ofString());

        HttpResponse<String> resp = HTTP.send(
                get("/api/v1/registry/services/tech-stacks"), HttpResponse.BodyHandlers.ofString());
        assertThat(resp.statusCode()).isEqualTo(200);
        JsonNode items = MAPPER.readTree(resp.body()).get("data");
        assertThat(items.isArray()).isTrue();
        List<String> stacks = new ArrayList<>();
        items.forEach(n -> stacks.add(n.asString()));
        assertThat(stacks).contains("rust", "wasm");
    }

    @Test
    void filterBySearch() throws Exception {
        HttpResponse<String> created = HTTP.send(
                post("/api/v1/registry/services", """
                        {"name":"billing-processor","description":"processes invoices for billing"}"""),
                HttpResponse.BodyHandlers.ofString());
        assertThat(created.statusCode()).isEqualTo(201);
        String svcId = MAPPER.readTree(created.body()).get("data").get("id").asString();

        HttpResponse<String> filtered = HTTP.send(
                get("/api/v1/registry/services?search=billing&limit=50"), HttpResponse.BodyHandlers.ofString());
        assertThat(filtered.statusCode()).isEqualTo(200);
        JsonNode items = MAPPER.readTree(filtered.body()).get("data").get("items");
        boolean found = false;
        for (JsonNode item : items) {
            if (svcId.equals(item.get("id").asString())) {
                found = true;
                break;
            }
        }
        assertThat(found).as("service matching search term should appear in results").isTrue();
    }

    private HttpRequest post(String path, String body) {
        return HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header("X-Tenant-Id", TENANT.toString())
                .header(InternalTokens.HEADER, InternalTokens.token("registry", TENANT, null, "ADMIN"))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
    }

    private HttpRequest get(String path) {
        return HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .header("X-Tenant-Id", TENANT.toString())
                .header(InternalTokens.HEADER, InternalTokens.token("registry", TENANT, null, "ADMIN"))
                .GET()
                .build();
    }

    @Test
    void filterByUnowned() throws Exception {
        HttpResponse<String> teamResp = HTTP.send(
                postAdmin("/api/v1/registry/teams", """
                        {"name":"unowned-filter-team"}"""), HttpResponse.BodyHandlers.ofString());
        String teamId = MAPPER.readTree(teamResp.body()).get("data").get("id").asString();

        HttpResponse<String> ownedResp = HTTP.send(
                post("/api/v1/registry/services", String.format("""
                        {"name":"unowned-filter-owned","teamId":"%s"}""", teamId)),
                HttpResponse.BodyHandlers.ofString());
        String ownedId = MAPPER.readTree(ownedResp.body()).get("data").get("id").asString();

        HttpResponse<String> orphanResp = HTTP.send(
                post("/api/v1/registry/services", """
                        {"name":"unowned-filter-orphan"}"""), HttpResponse.BodyHandlers.ofString());
        String orphanId = MAPPER.readTree(orphanResp.body()).get("data").get("id").asString();

        HttpResponse<String> filtered = HTTP.send(
                get("/api/v1/registry/services?unowned=true&limit=50"), HttpResponse.BodyHandlers.ofString());
        assertThat(filtered.statusCode()).isEqualTo(200);

        JsonNode items = MAPPER.readTree(filtered.body()).get("data").get("items");
        boolean orphanFound = false;
        for (JsonNode item : items) {
            assertThat(item.get("teamId").isNull())
                    .as("unowned filter must return only services with null teamId")
                    .isTrue();
            if (orphanId.equals(item.get("id").asString())) orphanFound = true;
            assertThat(item.get("id").asString()).isNotEqualTo(ownedId);
        }
        assertThat(orphanFound).as("orphan service must appear in unowned=true results").isTrue();
    }

    private HttpRequest put(String path, String body) {
        return HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header("X-Tenant-Id", TENANT.toString())
                .header(InternalTokens.HEADER, InternalTokens.token("registry", TENANT, null, "ADMIN"))
                .PUT(HttpRequest.BodyPublishers.ofString(body))
                .build();
    }

    private HttpRequest postAdmin(String path, String body) {
        return HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header("X-Tenant-Id", TENANT.toString())
                .header(InternalTokens.HEADER, InternalTokens.token("registry", TENANT, null, "ADMIN"))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
    }
}

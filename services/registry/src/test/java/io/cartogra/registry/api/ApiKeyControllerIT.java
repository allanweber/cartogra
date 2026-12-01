package io.cartogra.registry.api;

import io.cartogra.test.KafkaTestSupport;
import io.cartogra.test.PostgresTestSupport;
import io.cartogra.web.security.InternalTokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** The spans:write scope and the scope filter of the key list (plan 037: S-13 to S-15). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiKeyControllerIT {

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final String PATH = "/api/v1/registry/api-keys";

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    @LocalServerPort
    private int port;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> PostgresTestSupport.POSTGRES.getJdbcUrl() + "&currentSchema=registry");
        registry.add("spring.datasource.username", () -> PostgresTestSupport.APP_USER);
        registry.add("spring.datasource.password", () -> PostgresTestSupport.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> PostgresTestSupport.OWNER_USER);
        registry.add("spring.flyway.password", () -> PostgresTestSupport.OWNER_PASSWORD);
        registry.add("spring.kafka.bootstrap-servers", KafkaTestSupport.KAFKA::getBootstrapServers);
    }

    @Test
    void memberCannotCreateSpansWriteKey() throws Exception {
        UUID tenant = seedTenant("business");
        UUID member = createUser(tenant);

        HttpResponse<String> resp = send("POST", tenant, member, "MEMBER", PATH,
                "{\"name\":\"ledger-service\",\"scopes\":[\"spans:write\"]}");

        assertThat(resp.statusCode()).isEqualTo(403);
        assertThat(count("SELECT COUNT(*) FROM api_keys WHERE tenant_id = :t", tenant)).isZero();
    }

    @Test
    void adminCreatesSpansWriteKeyWithOneAuditEvent() throws Exception {
        UUID tenant = seedTenant("business");
        UUID admin = createUser(tenant);
        for (int i = 0; i < 3; i++) {
            insertKey(tenant, admin, "existing-" + i, "ci:check");
        }

        HttpResponse<String> resp = send("POST", tenant, admin, "ADMIN", PATH,
                "{\"name\":\"ledger-service\",\"scopes\":[\"spans:write\"]}");

        assertThat(resp.statusCode()).isEqualTo(201);
        JsonNode data = objectMapper.readTree(resp.body()).get("data");
        String key = data.get("key").asString();
        assertThat(data.get("scopes").get(0).asString()).isEqualTo("spans:write");
        UUID id = UUID.fromString(data.get("id").asString());
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT key_hash FROM api_keys WHERE id = :id", Map.of("id", id));
        assertThat(row.get("key_hash").toString().trim()).isEqualTo(sha256(key));
        assertThat(auditEvents(tenant, id)).hasSize(1);
    }

    @Test
    void listFiltersByScope() throws Exception {
        UUID tenant = seedTenant("enterprise");
        UUID other = seedTenant("enterprise");
        UUID admin = createUser(tenant);
        insertKey(tenant, admin, "ci", "ci:check");
        insertKey(tenant, admin, "spans-a", "spans:write");
        insertKey(tenant, admin, "spans-b", "spans:write");
        insertKey(other, createUser(other), "spans-other", "spans:write");

        HttpResponse<String> filtered = send("GET", tenant, admin, "ADMIN", PATH + "?scope=spans:write", null);
        HttpResponse<String> all = send("GET", tenant, admin, "ADMIN", PATH, null);
        HttpResponse<String> unknown = send("GET", tenant, admin, "ADMIN", PATH + "?scope=unknown", null);

        assertThat(filtered.statusCode()).isEqualTo(200);
        JsonNode page = objectMapper.readTree(filtered.body()).get("data");
        assertThat(page.get("items").size()).isEqualTo(2);
        for (JsonNode item : page.get("items")) {
            assertThat(item.get("scopes").get(0).asString()).isEqualTo("spans:write");
            assertThat(item.get("name").asString()).startsWith("spans-").isNotEqualTo("spans-other");
        }
        assertThat(page.get("total").asLong()).isEqualTo(2);
        assertThat(objectMapper.readTree(all.body()).get("data").get("total").asLong()).isEqualTo(3);
        assertThat(unknown.statusCode()).isEqualTo(400);
    }

    private HttpResponse<String> send(String method, UUID tenant, UUID user, String role, String path, String body)
            throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header("X-Tenant-Id", tenant.toString())
                .header(InternalTokens.HEADER, InternalTokens.token("registry", tenant, user, role))
                .method(method, body == null
                        ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private UUID seedTenant(String planSlug) {
        UUID tenantId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO tenants (tenant_id, name, slug, plan_id)
                SELECT :tenantId, 'Test Tenant', 'test-tenant-' || :tenantId,
                       (SELECT id FROM billing_plans WHERE slug = :plan)
                """, new MapSqlParameterSource().addValue("tenantId", tenantId).addValue("plan", planSlug));
        return tenantId;
    }

    private UUID createUser(UUID tenantId) {
        return jdbc.queryForObject("""
                INSERT INTO users (tenant_id, email, auth_provider, roles)
                VALUES (:tenantId, :email, 'local', '{ADMIN}') RETURNING id
                """, new MapSqlParameterSource("tenantId", tenantId)
                .addValue("email", UUID.randomUUID() + "@test.invalid"), UUID.class);
    }

    private UUID insertKey(UUID tenant, UUID creator, String name, String scope) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO api_keys (id, tenant_id, name, key_hash, key_prefix, scopes, created_by)
                VALUES (:id, :t, :name, :hash, 'cgk_abcdefgh', ARRAY[:scope], :by)
                """, new MapSqlParameterSource().addValue("id", id).addValue("t", tenant).addValue("name", name)
                .addValue("hash", sha256(id.toString())).addValue("scope", scope).addValue("by", creator));
        return id;
    }

    private List<Map<String, Object>> auditEvents(UUID tenant, UUID entityId) {
        return jdbc.queryForList("""
                SELECT action, actor_id, payload::text AS payload FROM audit_events
                WHERE tenant_id = :t AND entity_type = 'api_key' AND entity_id = :e
                """, new MapSqlParameterSource().addValue("t", tenant).addValue("e", entityId));
    }

    private int count(String sql, UUID param) {
        return jdbc.queryForObject(sql, new MapSqlParameterSource("t", param), Integer.class);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

package io.cartogra.registry;

import io.cartogra.test.KafkaTestSupport;
import io.cartogra.test.PostgresTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V022 adds the Intake Limit columns (plan 037: BR-9, BR-15, S-12). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OtlpIntakeLimitMigrationIT {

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

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void plansHaveIntakeLimitsAndOverridesAreNullable() {
        assertThat(limits("free")).containsEntry("otlp_requests_per_day", 100L).containsEntry("otlp_burst", 10);
        assertThat(limits("business")).containsEntry("otlp_requests_per_day", 4_320_000L)
                .containsEntry("otlp_burst", 100);
        assertThat(limits("enterprise")).containsEntry("otlp_requests_per_day", 8_640_000L)
                .containsEntry("otlp_burst", 200);

        UUID tenant = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO tenants (tenant_id, name, slug, plan_id)
                SELECT ?, 'T', 'otlp-' || ?, (SELECT id FROM billing_plans WHERE slug = 'free')
                """, tenant, tenant.toString());
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT otlp_requests_per_day_override AS d, otlp_burst_override AS b FROM tenants WHERE tenant_id = ?",
                tenant);
        assertThat(row.get("d")).isNull();
        assertThat(row.get("b")).isNull();

        assertThatThrownBy(() -> jdbc.update(
                "UPDATE tenants SET otlp_requests_per_day_override = 0 WHERE tenant_id = ?", tenant))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "UPDATE tenants SET otlp_burst_override = 0 WHERE tenant_id = ?", tenant))
                .isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("UPDATE tenants SET otlp_requests_per_day_override = 43200000, otlp_burst_override = 1000 WHERE tenant_id = ?",
                tenant);
    }

    private Map<String, Object> limits(String slug) {
        return jdbc.queryForMap("SELECT otlp_requests_per_day, otlp_burst FROM billing_plans WHERE slug = ?", slug);
    }
}

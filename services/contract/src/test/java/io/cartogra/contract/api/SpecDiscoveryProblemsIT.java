package io.cartogra.contract.api;

import io.cartogra.contract.AbstractContractIT;
import io.cartogra.contract.ContractHttp;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpResponse;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SpecDiscoveryProblemsIT extends AbstractContractIT {

    @LocalServerPort
    int port;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    NamedParameterJdbcTemplate jdbc;

    ContractHttp http;
    UUID tenant;

    @BeforeEach
    void setUp() {
        http = new ContractHttp(port);
        tenant = UUID.randomUUID();
    }

    @Test
    void listsRejectedAndLongPendingSpecsOfTheTenantOnly() {
        spec(tenant, "halcyon/topology", "REJECTED", true, "[\"responses.201.description is missing\"]", "1 minute");
        spec(tenant, "halcyon/typo", "PENDING", true, null, "10 minutes");
        spec(tenant, "halcyon/just-found", "PENDING", true, null, "1 minute");
        spec(tenant, "halcyon/registry", "APPLIED", true, null, "1 minute");
        spec(tenant, "halcyon/fixed", "REJECTED", false, "[\"old error\"]", "1 hour");
        spec(UUID.randomUUID(), "other/rejected", "REJECTED", true, "[\"x\"]", "1 minute");

        HttpResponse<String> resp = http.read(tenant, "/discovery-problems");

        assertThat(resp.statusCode()).as(resp.body()).isEqualTo(200);
        JsonNode problems = objectMapper.readTree(resp.body()).get("data");
        assertThat(problems).hasSize(2);
        assertThat(problems.get(0).get("repository").stringValue()).isEqualTo("halcyon/topology");
        assertThat(problems.get(0).get("problem").stringValue()).isEqualTo("INVALID_SPEC");
        assertThat(problems.get(0).get("errors").get(0).stringValue()).isEqualTo("responses.201.description is missing");
        assertThat(problems.get(1).get("repository").stringValue()).isEqualTo("halcyon/typo");
        assertThat(problems.get(1).get("problem").stringValue()).isEqualTo("NO_MATCHING_SERVICE");
        assertThat(problems.get(1).get("filePath").stringValue()).isEqualTo("openapi.yaml");
    }

    private void spec(UUID tenantId, String repository, String status, boolean latest, String errors, String age) {
        jdbc.update("""
                INSERT INTO discovered_specs
                    (tenant_id, repository_full_name, file_path, content_sha256, spec_raw, status, is_latest, errors,
                     created_at)
                VALUES (:t, :r, 'openapi.yaml', repeat('a', 64), 'openapi: 3.0.3', :s, :l, CAST(:e AS jsonb),
                        now() - CAST(:age AS interval))
                """, new MapSqlParameterSource()
                .addValue("t", tenantId).addValue("r", repository).addValue("s", status).addValue("l", latest)
                .addValue("e", errors).addValue("age", age));
    }
}

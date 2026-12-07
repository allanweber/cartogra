package io.cartogra.ingestion.domain;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MonorepoServiceTest {

    private static final List<String> PROBE_ORDER = List.of("custom/spec.yaml", "openapi.yaml", "docs/openapi.yaml");

    @Test
    void theExternalIdIsTheRepositoryAndTheFolder() {
        assertThat(new MonorepoService("halcyon/platform", "services/registry", "registry", null).externalId())
                .isEqualTo("halcyon/platform#services/registry");
    }

    @Test
    void aRowWithASpecFileProbesOnlyThatFile() {
        var row = new MonorepoService("halcyon/platform", "services/registry", "registry",
                "docs/api/registry.openapi.yaml");

        assertThat(row.specProbeOrder(PROBE_ORDER)).containsExactly("docs/api/registry.openapi.yaml");
    }

    @Test
    void aRowWithoutASpecFileProbesTheTenantOrderInsideTheFolder() {
        var row = new MonorepoService("halcyon/platform", "services/registry", "registry", null);

        assertThat(row.specProbeOrder(PROBE_ORDER)).containsExactly(
                "services/registry/custom/spec.yaml", "services/registry/openapi.yaml",
                "services/registry/docs/openapi.yaml");
    }
}

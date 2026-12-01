package io.cartogra.gateway.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ApiKeyAllowlistTest {

    private static final String OTLP = "/api/otlp/v1/traces";

    @Test
    void otlpTracesNeedsSpansWrite() {
        assertThat(ApiKeyAllowlist.requiredScope("POST", OTLP)).contains("spans:write");
        assertThat(ApiKeyAllowlist.requiredScope("POST", OTLP + "/")).contains("spans:write");
        assertThat(ApiKeyAllowlist.requiredScope("GET", OTLP)).isEmpty();
        assertThat(ApiKeyAllowlist.requiredScope("POST", OTLP + "//")).isEmpty();
        assertThat(ApiKeyAllowlist.requiredScope("POST", "/api/otlp/v1/metrics")).isEmpty();
    }

    @Test
    void otlpPathConstantIsTheAllowlistedPath() {
        assertThat(ApiKeyAllowlist.OTLP_TRACES_PATH).isEqualTo(OTLP);
    }
}

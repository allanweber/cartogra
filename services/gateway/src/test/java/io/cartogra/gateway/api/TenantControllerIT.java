package io.cartogra.gateway.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.cartogra.gateway.AbstractGatewayIT;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.security.crypto.password.PasswordEncoder;

/** BR-15 and S-12: the tenant response shows the effective Intake Limit. */
class TenantControllerIT extends AbstractGatewayIT {

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void tenantShowsEffectiveIntakeLimit() throws Exception {
        UUID freeTenant = UUID.randomUUID();
        seedTenant(freeTenant, "free", null, null);
        UUID overrideTenant = UUID.randomUUID();
        seedTenant(overrideTenant, "enterprise", 43_200_000L, 1000);

        mockMvc.perform(get("/api/auth/tenant").cookie(loginAsAdmin(freeTenant)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.plan.slug").value("free"))
            .andExpect(jsonPath("$.data.plan.otlpRequestsPerDay").value(100))
            .andExpect(jsonPath("$.data.plan.otlpBurst").value(10));
        mockMvc.perform(get("/api/auth/tenant").cookie(loginAsAdmin(overrideTenant)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.plan.slug").value("enterprise"))
            .andExpect(jsonPath("$.data.plan.otlpRequestsPerDay").value(43_200_000))
            .andExpect(jsonPath("$.data.plan.otlpBurst").value(1000));
    }

    private Cookie loginAsAdmin(UUID tenantId) throws Exception {
        String email = "tenant-limit-" + UUID.randomUUID() + "@test.com";
        superuserJdbc().update("""
            INSERT INTO users (tenant_id, email, auth_provider, password_hash, email_verified, roles)
            VALUES (:tenantId, :email, 'local', :hash, true, ARRAY['ADMIN']::text[])
            """, new MapSqlParameterSource().addValue("tenantId", tenantId).addValue("email", email)
            .addValue("hash", passwordEncoder.encode("Pass1!")));
        String body = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"email":"%s","password":"Pass1!","tenantId":"%s"}
                    """.formatted(email, tenantId)))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        return new Cookie("jwt", JsonPath.read(body, "$.data.accessToken"));
    }
}

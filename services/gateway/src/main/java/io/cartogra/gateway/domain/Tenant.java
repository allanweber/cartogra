package io.cartogra.gateway.domain;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

/**
 * A tenant. The two OTLP override fields are set by an operator with SQL. A null field means "use the plan".
 */
public record Tenant(
    UUID id,
    UUID tenantId,
    String name,
    String slug,
    String plan,
    Instant createdAt,
    Instant updatedAt,
    Instant deletedAt,
    boolean publicSandbox,
    @Nullable Long otlpRequestsPerDayOverride,
    @Nullable Integer otlpBurstOverride
) {

    public Tenant(UUID id, UUID tenantId, String name, String slug, String plan, Instant createdAt,
            Instant updatedAt, Instant deletedAt, boolean publicSandbox) {
        this(id, tenantId, name, slug, plan, createdAt, updatedAt, deletedAt, publicSandbox, null, null);
    }

    /** The Intake Limit of this tenant: each override wins over the value of the plan. */
    public IntakeLimit intakeLimit(BillingPlan billingPlan) {
        return new IntakeLimit(
            otlpRequestsPerDayOverride != null ? otlpRequestsPerDayOverride : billingPlan.otlpRequestsPerDay(),
            otlpBurstOverride != null ? otlpBurstOverride : billingPlan.otlpBurst());
    }
}

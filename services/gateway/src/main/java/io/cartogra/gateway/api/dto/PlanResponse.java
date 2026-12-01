package io.cartogra.gateway.api.dto;

import io.cartogra.gateway.domain.BillingPlan;
import io.cartogra.gateway.domain.IntakeLimit;

public record PlanResponse(
    String name,
    String slug,
    int maxServices,
    int maxUsers,
    int maxApiKeys,
    int maxScmConnections,
    int maxK8sClusters,
    boolean ssoEnabled,
    int rateLimitReplenish,
    int rateLimitBurst,
    long otlpRequestsPerDay,
    int otlpBurst
) {
    /** The plan with the effective Intake Limit of the tenant (the override applied). */
    public static PlanResponse from(BillingPlan p, IntakeLimit intakeLimit) {
        return new PlanResponse(
            p.name(), p.slug(), p.maxServices(), p.maxUsers(), p.maxApiKeys(),
            p.maxScmConnections(), p.maxK8sClusters(), p.ssoEnabled(),
            p.rateLimitReplenish(), p.rateLimitBurst(), intakeLimit.requestsPerDay(), intakeLimit.burst());
    }
}

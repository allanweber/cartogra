package io.cartogra.gateway.domain;

/**
 * The Intake Limit of a tenant: the OTLP requests each day, and the burst. The values come from the override of
 * the tenant when it is set, else from the billing plan.
 */
public record IntakeLimit(long requestsPerDay, int burst) {

    private static final double SECONDS_PER_DAY = 86_400.0;

    public IntakeLimit {
        if (requestsPerDay <= 0 || burst <= 0) {
            throw new IllegalArgumentException("The Intake Limit must be positive");
        }
    }

    /** The tokens that the bucket gets each second. */
    public double refillPerSecond() {
        return requestsPerDay / SECONDS_PER_DAY;
    }
}

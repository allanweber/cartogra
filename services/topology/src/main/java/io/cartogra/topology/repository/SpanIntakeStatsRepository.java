package io.cartogra.topology.repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface SpanIntakeStatsRepository {

    /**
     * Sets {@code last_span_at} of the tenant to {@code now}. The write is throttled: an existing row changes only
     * when its value is more than one minute older than {@code now}.
     */
    void touch(UUID tenantId, Instant now);

    Optional<Instant> find(UUID tenantId);
}

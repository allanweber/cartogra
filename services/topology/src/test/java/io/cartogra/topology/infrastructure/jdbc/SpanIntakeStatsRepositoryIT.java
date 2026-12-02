package io.cartogra.topology.infrastructure.jdbc;

import static org.assertj.core.api.Assertions.assertThat;

import io.cartogra.topology.AbstractTopologyIT;
import io.cartogra.topology.repository.SpanIntakeStatsRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class SpanIntakeStatsRepositoryIT extends AbstractTopologyIT {

    @Autowired
    SpanIntakeStatsRepository repository;

    @Test
    void touchIsThrottledToOneMinute() {
        UUID tenant = UUID.randomUUID();
        Instant first = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        repository.touch(tenant, first);
        assertThat(repository.find(tenant)).contains(first);

        repository.touch(tenant, first.plusSeconds(30));
        assertThat(repository.find(tenant)).contains(first);

        Instant later = first.plusSeconds(120);
        repository.touch(tenant, later);
        assertThat(repository.find(tenant)).contains(later);
    }

    @Test
    void findIsEmptyForATenantWithoutSpans() {
        assertThat(repository.find(UUID.randomUUID())).isEmpty();
    }
}

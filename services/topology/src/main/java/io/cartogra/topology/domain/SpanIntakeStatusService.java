package io.cartogra.topology.domain;

import io.cartogra.topology.repository.DependencyRepository;
import io.cartogra.topology.repository.SpanIntakeStatsRepository;
import io.cartogra.topology.repository.UnresolvedSpanServiceRepository;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class SpanIntakeStatusService {

    public record Status(@Nullable Instant lastSpanAt, long observedEdgeCount, long unresolvedServiceCount) {}

    private final SpanIntakeStatsRepository statsRepository;
    private final DependencyRepository dependencyRepository;
    private final UnresolvedSpanServiceRepository unresolvedRepository;

    public SpanIntakeStatusService(SpanIntakeStatsRepository statsRepository,
                                   DependencyRepository dependencyRepository,
                                   UnresolvedSpanServiceRepository unresolvedRepository) {
        this.statsRepository = statsRepository;
        this.dependencyRepository = dependencyRepository;
        this.unresolvedRepository = unresolvedRepository;
    }

    @Transactional(readOnly = true)
    public Status status(UUID tenantId) {
        return new Status(statsRepository.find(tenantId).orElse(null),
                dependencyRepository.countObserved(tenantId),
                unresolvedRepository.countActive(tenantId));
    }
}

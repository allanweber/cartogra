package io.cartogra.topology.api.dto;

import io.cartogra.topology.domain.SpanIntakeStatusService.Status;
import org.jspecify.annotations.Nullable;

import java.time.Instant;

public record SpanIntakeStatusResponse(
        @Nullable Instant lastSpanAt,
        long observedEdgeCount,
        long unresolvedServiceCount
) {
    public static SpanIntakeStatusResponse from(Status status) {
        return new SpanIntakeStatusResponse(status.lastSpanAt(), status.observedEdgeCount(),
                status.unresolvedServiceCount());
    }
}

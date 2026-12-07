package io.cartogra.contract.api.dto;

import io.cartogra.contract.domain.SpecProblem;

import java.time.Instant;
import java.util.List;

public record SpecProblemResponse(
        String repository,
        String filePath,
        String problem,
        List<String> errors,
        Instant seenAt
) {
    public static SpecProblemResponse from(SpecProblem problem) {
        return new SpecProblemResponse(
                problem.repositoryFullName(),
                problem.filePath(),
                switch (problem.status()) {
                    case REJECTED -> "INVALID_SPEC";
                    case PENDING -> "NO_MATCHING_SERVICE";
                    default -> throw new IllegalArgumentException("Not a spec problem: " + problem.status());
                },
                problem.errors(),
                problem.seenAt());
    }
}

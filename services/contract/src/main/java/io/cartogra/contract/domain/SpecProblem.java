package io.cartogra.contract.domain;

import java.time.Instant;
import java.util.List;

/**
 * The latest spec seen at a repository and path that gave no contract: the parser rejected it, or no service has its
 * repository as external id.
 */
public record SpecProblem(
        String repositoryFullName,
        String filePath,
        DiscoveredSpecStatus status,
        List<String> errors,
        Instant seenAt
) {
    public SpecProblem {
        errors = List.copyOf(errors);
    }
}

package io.cartogra.gateway.domain;

import java.util.Set;
import java.util.UUID;

/** An active API key: the identity and the Intake Limit of its tenant that the gateway needs after the lookup. */
public record ApiKey(UUID id, UUID tenantId, Set<String> scopes, IntakeLimit intakeLimit) {

    public ApiKey {
        scopes = Set.copyOf(scopes);
    }
}

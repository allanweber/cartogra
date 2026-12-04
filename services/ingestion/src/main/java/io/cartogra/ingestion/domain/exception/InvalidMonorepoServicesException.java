package io.cartogra.ingestion.domain.exception;

import java.util.Map;

/** A monorepo service list that breaks a validation rule. The details map each bad field to its reason. */
public class InvalidMonorepoServicesException extends RuntimeException {

    private final Map<String, Object> details;

    public InvalidMonorepoServicesException(String message, Map<String, Object> details) {
        super(message);
        this.details = Map.copyOf(details);
    }

    public Map<String, Object> details() {
        return details;
    }
}

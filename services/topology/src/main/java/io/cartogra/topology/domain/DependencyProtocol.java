package io.cartogra.topology.domain;

public enum DependencyProtocol {
    HTTP,
    GRPC,
    KAFKA,
    DB,
    TOPIC;

    /**
     * A caller of a direct protocol fails when its target fails. A topic edge is async: the producer writes and
     * continues. The blast radius, SPOF, and cycles follow only the edges of a protocol that propagates failure.
     */
    public boolean propagatesFailure() {
        return this != TOPIC;
    }

    public String toDbValue() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    public static DependencyProtocol fromDbValue(String value) {
        return valueOf(value.toUpperCase(java.util.Locale.ROOT));
    }
}

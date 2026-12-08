package io.cartogra.topology.repository;

import java.util.UUID;

/** A source and target service of an edge, without a protocol. */
public record EdgePair(UUID sourceServiceId, UUID targetServiceId) {
}

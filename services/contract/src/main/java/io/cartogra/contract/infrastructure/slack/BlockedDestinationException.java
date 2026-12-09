package io.cartogra.contract.infrastructure.slack;

/** A webhook host is not valid, cannot be resolved, or resolves to an address that the blocklist refuses. */
final class BlockedDestinationException extends RuntimeException {

    BlockedDestinationException(String message) {
        super(message);
    }
}

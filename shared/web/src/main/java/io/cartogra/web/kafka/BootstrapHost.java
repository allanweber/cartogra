package io.cartogra.web.kafka;

import org.jspecify.annotations.Nullable;

/**
 * The first host of a Kafka {@code bootstrap.servers} value, as written in the config. It is never resolved to
 * an IP, so that it matches the name of a service in the catalog.
 */
final class BootstrapHost {

    private BootstrapHost() {
    }

    static @Nullable String firstOf(@Nullable Object bootstrapServers) {
        if (bootstrapServers == null) {
            return null;
        }
        String first = bootstrapServers.toString().split(",")[0].trim();
        int scheme = first.indexOf("://");
        if (scheme >= 0) {
            first = first.substring(scheme + 3);
        }
        String host;
        if (first.startsWith("[")) {
            int end = first.indexOf(']');
            host = end > 0 ? first.substring(1, end) : first;
        } else {
            int colon = first.lastIndexOf(':');
            host = colon > 0 ? first.substring(0, colon) : first;
        }
        return host.isBlank() ? null : host;
    }
}

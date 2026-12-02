package io.cartogra.gateway.domain;

import java.util.Set;

/**
 * The attributes that Topology reads. {@link OtlpRequestDecoder} keeps only these keys while it reads the body,
 * and {@link OtlpSpanSanitizer} checks them. All other attributes are dropped.
 */
public final class OtlpAttributeAllowlist {

    public static final String SERVICE_NAME = "service.name";
    public static final String TEMPORARY_DESTINATION = "messaging.destination.temporary";

    public static final Set<String> RESOURCE = Set.of(SERVICE_NAME);

    public static final Set<String> SPAN = Set.of(
            "peer.service", "server.address", "db.system", "db.namespace", "db.name", "rpc.system",
            "http.request.method", "http.method", "messaging.system", "messaging.destination.name",
            TEMPORARY_DESTINATION);

    private OtlpAttributeAllowlist() {
    }
}

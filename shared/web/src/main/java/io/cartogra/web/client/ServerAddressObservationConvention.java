package io.cartogra.web.client;

import io.micrometer.common.KeyValue;
import io.micrometer.common.KeyValues;
import org.springframework.http.client.observation.ClientRequestObservationContext;
import org.springframework.http.client.observation.DefaultClientRequestObservationConvention;

/**
 * The default {@code RestClient} observation names the target host {@code client.name}. The topology service
 * reads the peer of a CLIENT span from {@code server.address}, so this convention adds that key.
 */
public class ServerAddressObservationConvention extends DefaultClientRequestObservationConvention {

    private static final String SERVER_ADDRESS = "server.address";

    @Override
    public KeyValues getLowCardinalityKeyValues(ClientRequestObservationContext context) {
        var uri = context.getCarrier() != null ? context.getCarrier().getURI() : null;
        String host = uri != null ? uri.getHost() : null;
        return super.getLowCardinalityKeyValues(context)
                .and(KeyValue.of(SERVER_ADDRESS, host != null ? host : KeyValue.NONE_VALUE));
    }
}

package io.cartogra.web.kafka;

import io.micrometer.common.KeyValue;
import io.micrometer.common.KeyValues;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.micrometer.KafkaRecordSenderContext;
import org.springframework.kafka.support.micrometer.KafkaTemplateObservation;

/**
 * The default template observation does not name the broker. The topology service reads the broker of a
 * PRODUCER span from {@code server.address}, so this convention adds that key from the first host of the
 * bootstrap servers.
 */
public class ServerAddressTemplateObservationConvention
        extends KafkaTemplateObservation.DefaultKafkaTemplateObservationConvention {

    static final String SERVER_ADDRESS = "server.address";

    private final String host;

    public ServerAddressTemplateObservationConvention(String bootstrapServers) {
        this.host = BootstrapHost.firstOf(bootstrapServers);
    }

    @Override
    public KeyValues getLowCardinalityKeyValues(KafkaRecordSenderContext context) {
        var keyValues = super.getLowCardinalityKeyValues(context);
        return host == null ? keyValues : keyValues.and(KeyValue.of(SERVER_ADDRESS, host));
    }

    public static void apply(KafkaTemplate<?, ?> template) {
        Object bootstrapServers = template.getProducerFactory().getConfigurationProperties().get("bootstrap.servers");
        if (BootstrapHost.firstOf(bootstrapServers) != null) {
            template.setObservationConvention(new ServerAddressTemplateObservationConvention(bootstrapServers.toString()));
        }
    }
}

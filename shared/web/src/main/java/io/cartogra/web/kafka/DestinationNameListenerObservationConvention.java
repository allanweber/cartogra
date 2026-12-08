package io.cartogra.web.kafka;

import io.micrometer.common.KeyValue;
import io.micrometer.common.KeyValues;
import org.springframework.kafka.config.ContainerCustomizer;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.support.micrometer.KafkaListenerObservation;
import org.springframework.kafka.support.micrometer.KafkaRecordReceiverContext;

/**
 * The default listener observation names the topic {@code messaging.source.name}. The topology service
 * reads the topic of a CONSUMER span from {@code messaging.destination.name}, so this convention adds that key.
 * It also adds {@code server.address}, the first host of the bootstrap servers, for the edge to the broker.
 */
public class DestinationNameListenerObservationConvention
        extends KafkaListenerObservation.DefaultKafkaListenerObservationConvention {

    private static final String DESTINATION_NAME = "messaging.destination.name";
    private static final String SERVER_ADDRESS = "server.address";

    private final String host;

    public DestinationNameListenerObservationConvention(String bootstrapServers) {
        this.host = BootstrapHost.firstOf(bootstrapServers);
    }

    @Override
    public KeyValues getLowCardinalityKeyValues(KafkaRecordReceiverContext context) {
        var keyValues = super.getLowCardinalityKeyValues(context).and(KeyValue.of(DESTINATION_NAME, context.getSource()));
        return host == null ? keyValues : keyValues.and(KeyValue.of(SERVER_ADDRESS, host));
    }

    public static ContainerCustomizer<Object, Object, ConcurrentMessageListenerContainer<Object, Object>> customizer(
            String bootstrapServers) {
        var convention = new DestinationNameListenerObservationConvention(bootstrapServers);
        return container -> container.getContainerProperties().setObservationConvention(convention);
    }
}

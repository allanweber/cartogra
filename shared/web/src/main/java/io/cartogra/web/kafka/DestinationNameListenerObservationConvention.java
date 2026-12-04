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
 */
public class DestinationNameListenerObservationConvention
        extends KafkaListenerObservation.DefaultKafkaListenerObservationConvention {

    private static final String DESTINATION_NAME = "messaging.destination.name";

    @Override
    public KeyValues getLowCardinalityKeyValues(KafkaRecordReceiverContext context) {
        return super.getLowCardinalityKeyValues(context).and(KeyValue.of(DESTINATION_NAME, context.getSource()));
    }

    public static ContainerCustomizer<Object, Object, ConcurrentMessageListenerContainer<Object, Object>> customizer() {
        var convention = new DestinationNameListenerObservationConvention();
        return container -> container.getContainerProperties().setObservationConvention(convention);
    }
}

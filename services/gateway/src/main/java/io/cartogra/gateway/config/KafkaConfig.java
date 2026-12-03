package io.cartogra.gateway.config;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;

import java.util.Map;

/**
 * The producer of the spans topic. The gateway is the only writer of that topic. The producer waits for all
 * in-sync replicas. The send timeout also limits the delivery time, the request time, and the block time of
 * the producer, so a Kafka outage gives an error to the client after the timeout.
 */
@Configuration
public class KafkaConfig {

    @Bean
    public ProducerFactory<String, String> spansProducerFactory(
            @Value("${spring.kafka.bootstrap-servers:localhost:9092}") String bootstrapServers,
            OtlpIntakeProperties props) {
        long timeoutMs = props.sendTimeout().toMillis();
        Map<String, Object> config = Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ProducerConfig.ACKS_CONFIG, "all",
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, (int) timeoutMs,
                ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, (int) (timeoutMs / 2),
                ProducerConfig.MAX_BLOCK_MS_CONFIG, timeoutMs);
        return new DefaultKafkaProducerFactory<>(config);
    }

    @Bean
    public KafkaTemplate<String, String> spansKafkaTemplate(ProducerFactory<String, String> spansProducerFactory) {
        var template = new KafkaTemplate<>(spansProducerFactory);
        template.setObservationEnabled(true);
        return template;
    }
}

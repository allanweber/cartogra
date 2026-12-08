package io.cartogra.topology.config;

import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.config.ContainerCustomizer;
import io.cartogra.web.kafka.DestinationNameListenerObservationConvention;
import io.cartogra.topology.domain.exception.UnattributedSpanBatchException;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;
import tools.jackson.core.JacksonException;

import java.util.Map;

@Configuration
public class KafkaConfig {

    private static final String OTEL_SPAN_WORKER_ID = "otelSpanWorker";

    /**
     * Dedicated string-valued producer for dead-letter publishing — see registry's
     * KafkaConfig for the full rationale (raw JSON republish, not re-encoded).
     */
    @Bean
    public ProducerFactory<String, String> dlqProducerFactory(
            @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers) {
        var props = Map.<String, Object>of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        return new DefaultKafkaProducerFactory<>(props, new StringSerializer(), new StringSerializer());
    }

    @Bean
    public KafkaTemplate<String, String> dlqKafkaTemplate(ProducerFactory<String, String> dlqProducerFactory) {
        var template = new KafkaTemplate<>(dlqProducerFactory);
        template.setObservationEnabled(true);
        return template;
    }

    @Bean
    public CommonErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> dlqKafkaTemplate) {
        var recoverer = new DeadLetterPublishingRecoverer(dlqKafkaTemplate,
                (record, ex) -> new TopicPartition(record.topic() + ".dlq", record.partition()));
        var errorHandler = new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 3));
        errorHandler.addNotRetryableExceptions(JacksonException.class, UnattributedSpanBatchException.class);
        return errorHandler;
    }

    @Bean
    public ContainerCustomizer<Object, Object, ConcurrentMessageListenerContainer<Object, Object>> listenerObservationCustomizer(
            @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers) {
        var destinationNames = DestinationNameListenerObservationConvention.customizer(bootstrapServers);
        return container -> {
            destinationNames.configure(container);
            if (OTEL_SPAN_WORKER_ID.equals(container.getListenerId())) {
                container.getContainerProperties().setObservationEnabled(false);
            }
        };
    }
}

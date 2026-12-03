package io.cartogra.topology.config;

import io.cartogra.common.audit.AuditEventPort;
import io.cartogra.web.audit.KafkaAuditEventAdapter;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import tools.jackson.databind.ObjectMapper;

@Configuration
public class AuditConfig {

    @Bean
    public AuditEventPort auditEventPort(ProducerFactory<String, String> dlqProducerFactory, ObjectMapper objectMapper,
                                         ObjectProvider<ObservationRegistry> observationRegistry) {
        var template = new KafkaTemplate<>(dlqProducerFactory);
        template.setObservationRegistry(observationRegistry.getIfAvailable(() -> ObservationRegistry.NOOP));
        template.setObservationEnabled(true);
        return new KafkaAuditEventAdapter(template, objectMapper);
    }
}

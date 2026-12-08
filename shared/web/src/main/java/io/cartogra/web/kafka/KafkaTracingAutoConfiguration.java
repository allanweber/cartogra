package io.cartogra.web.kafka;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.core.KafkaTemplate;

/** Gives each {@link KafkaTemplate} the convention that adds {@code server.address} to its PRODUCER span. */
@AutoConfiguration
@ConditionalOnClass(KafkaTemplate.class)
public class KafkaTracingAutoConfiguration {

    @Bean
    static BeanPostProcessor serverAddressTemplatePostProcessor() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessBeforeInitialization(Object bean, String beanName) {
                if (bean instanceof KafkaTemplate<?, ?> template) {
                    ServerAddressTemplateObservationConvention.apply(template);
                }
                return bean;
            }
        };
    }
}

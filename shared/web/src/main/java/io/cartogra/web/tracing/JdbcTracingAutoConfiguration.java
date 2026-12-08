package io.cartogra.web.tracing;

import io.micrometer.observation.ObservationPredicate;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.jdbc.datasource.JdbcTelemetry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

import javax.sql.DataSource;

/**
 * Makes a CLIENT span for each JDBC statement, with {@code db.system}, {@code server.address}, and
 * {@code db.namespace}. The topology service turns these spans into observed {@code db} edges. Set
 * {@code cartogra.tracing.jdbc.enabled=false} to switch it off. The observation of {@code @Scheduled} runs is
 * off too, so a scheduled statement has no parent span and makes no span.
 */
@AutoConfiguration
@ConditionalOnClass({DataSource.class, JdbcTelemetry.class, ObservationPredicate.class})
@ConditionalOnProperty(prefix = "cartogra.tracing.jdbc", name = "enabled", havingValue = "true", matchIfMissing = true)
public class JdbcTracingAutoConfiguration {

    static final String SCHEDULED_TASK_OBSERVATION = "tasks.scheduled.execution";

    @Bean
    ObservationPredicate scheduledTaskObservationPredicate() {
        return (name, _) -> !SCHEDULED_TASK_OBSERVATION.equals(name);
    }

    @Bean
    static BeanPostProcessor jdbcTracingDataSourcePostProcessor(ObjectProvider<OpenTelemetry> openTelemetry) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof DataSource dataSource) {
                    var otel = openTelemetry.getIfAvailable();
                    if (otel != null) {
                        return JdbcTelemetry.builder(new ParentOnlyOpenTelemetry(otel))
                                .setDataSourceInstrumenterEnabled(false)
                                .build()
                                .wrap(dataSource);
                    }
                }
                return bean;
            }
        };
    }
}

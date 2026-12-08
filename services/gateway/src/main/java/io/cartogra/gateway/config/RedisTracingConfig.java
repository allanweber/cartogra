package io.cartogra.gateway.config;

import io.lettuce.core.protocol.RedisCommand;
import io.lettuce.core.tracing.LettuceObservationContext;
import io.lettuce.core.tracing.LettuceObservationConvention;
import io.lettuce.core.tracing.MicrometerTracing;
import io.lettuce.core.tracing.TraceContext;
import io.lettuce.core.tracing.Tracer;
import io.lettuce.core.tracing.TracerProvider;
import io.lettuce.core.tracing.Tracing;
import io.micrometer.common.KeyValues;
import io.micrometer.observation.ObservationRegistry;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.Locale;
import org.springframework.boot.data.redis.autoconfigure.ClientResourcesBuilderCustomizer;
import org.springframework.boot.data.redis.autoconfigure.DataRedisProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Traces the Valkey commands. It replaces the Spring Boot Lettuce observation (excluded in
 * {@code GatewayApplication}) because that one sets no {@code server.address} and starts a root span for a
 * command with no parent.
 */
@Configuration(proxyBeanMethods = false)
public class RedisTracingConfig {

    private static final String SERVICE_NAME = "valkey";

    @Bean
    ClientResourcesBuilderCustomizer redisTracingCustomizer(ObservationRegistry registry,
            DataRedisProperties properties) {
        Tracing tracing = new ParentOnlyTracing(registry, new ServerAddressConvention(properties.getHost()));
        return builder -> builder.tracing(tracing);
    }

    record SocketEndpoint(SocketAddress address) implements Tracing.Endpoint {
    }

    static final class ParentOnlyTracing extends MicrometerTracing {

        private final Tracer delegate;

        ParentOnlyTracing(ObservationRegistry registry, LettuceObservationConvention convention) {
            super(registry, SERVICE_NAME, convention);
            this.delegate = super.getTracerProvider().getTracer();
        }

        @Override
        public TracerProvider getTracerProvider() {
            return () -> new Tracer() {
                @Override
                public Span nextSpan() {
                    return NoSpan.INSTANCE;
                }

                @Override
                public Span nextSpan(TraceContext traceContext) {
                    if (traceContext == null || traceContext == TraceContext.EMPTY) {
                        return NoSpan.INSTANCE;
                    }
                    return delegate.nextSpan(traceContext);
                }
            };
        }

        @Override
        public Endpoint createEndpoint(SocketAddress socketAddress) {
            return new SocketEndpoint(socketAddress);
        }
    }

    static final class NoSpan extends Tracer.Span {

        static final NoSpan INSTANCE = new NoSpan();

        @Override
        public Tracer.Span start(RedisCommand<?, ?, ?> command) {
            return this;
        }

        @Override
        public Tracer.Span name(String name) {
            return this;
        }

        @Override
        public Tracer.Span annotate(String value) {
            return this;
        }

        @Override
        public Tracer.Span tag(String key, String value) {
            return this;
        }

        @Override
        public Tracer.Span error(Throwable throwable) {
            return this;
        }

        @Override
        public Tracer.Span remoteEndpoint(Tracing.Endpoint endpoint) {
            return this;
        }

        @Override
        public void finish() {
        }
    }

    static final class ServerAddressConvention implements LettuceObservationConvention {

        private final String configuredHost;

        ServerAddressConvention(String configuredHost) {
            this.configuredHost = configuredHost;
        }

        @Override
        public KeyValues getLowCardinalityKeyValues(LettuceObservationContext context) {
            KeyValues values = KeyValues.of("db.system", "redis",
                    "db.operation", context.getRequiredCommand().getType().toString());
            if (context.getRequiredEndpoint() instanceof SocketEndpoint(SocketAddress address)
                    && address instanceof InetSocketAddress inet) {
                values = values.and("server.address", configuredHost, "server.port", Integer.toString(inet.getPort()));
            }
            return values;
        }

        @Override
        public String getContextualName(LettuceObservationContext context) {
            return context.getRequiredCommand().getType().toString().toLowerCase(Locale.ROOT);
        }

        @Override
        public boolean includeCommandArgsInSpanTags() {
            return false;
        }
    }
}

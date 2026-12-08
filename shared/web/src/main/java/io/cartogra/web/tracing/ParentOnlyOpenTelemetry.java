package io.cartogra.web.tracing;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanBuilder;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.api.trace.TracerBuilder;
import io.opentelemetry.api.trace.TracerProvider;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.ContextPropagators;

import java.util.concurrent.TimeUnit;
import java.time.Instant;

/**
 * An {@link OpenTelemetry} whose tracers start a span only when the parent span exists and is sampled. A
 * statement with no request or listener around it, or one inside a not-sampled trace, makes no span. The
 * JDBC library names the database {@code db.name}. The span builder adds the key {@code db.namespace} too, which
 * the topology service reads first.
 */
final class ParentOnlyOpenTelemetry implements OpenTelemetry {

    private final OpenTelemetry delegate;

    ParentOnlyOpenTelemetry(OpenTelemetry delegate) {
        this.delegate = delegate;
    }

    @Override
    public TracerProvider getTracerProvider() {
        var provider = delegate.getTracerProvider();
        return new TracerProvider() {
            @Override
            public Tracer get(String instrumentationScopeName) {
                return new ParentOnlyTracer(provider.get(instrumentationScopeName));
            }

            @Override
            public Tracer get(String instrumentationScopeName, String instrumentationScopeVersion) {
                return new ParentOnlyTracer(provider.get(instrumentationScopeName, instrumentationScopeVersion));
            }

            @Override
            public TracerBuilder tracerBuilder(String instrumentationScopeName) {
                var builder = provider.tracerBuilder(instrumentationScopeName);
                return new TracerBuilder() {
                    @Override
                    public TracerBuilder setSchemaUrl(String schemaUrl) {
                        builder.setSchemaUrl(schemaUrl);
                        return this;
                    }

                    @Override
                    public TracerBuilder setInstrumentationVersion(String instrumentationScopeVersion) {
                        builder.setInstrumentationVersion(instrumentationScopeVersion);
                        return this;
                    }

                    @Override
                    public Tracer build() {
                        return new ParentOnlyTracer(builder.build());
                    }
                };
            }
        };
    }

    @Override
    public ContextPropagators getPropagators() {
        return delegate.getPropagators();
    }

    private record ParentOnlyTracer(Tracer delegate) implements Tracer {
        @Override
        public SpanBuilder spanBuilder(String spanName) {
            return new ParentOnlySpanBuilder(delegate.spanBuilder(spanName));
        }
    }

    private static final class ParentOnlySpanBuilder implements SpanBuilder {

        private static final String LEGACY_DB_NAME = "db.name";
        private static final String DB_NAMESPACE = "db.namespace";

        private final SpanBuilder delegate;
        private Context parent = Context.current();

        ParentOnlySpanBuilder(SpanBuilder delegate) {
            this.delegate = delegate;
        }

        @Override
        public SpanBuilder setParent(Context context) {
            parent = context;
            delegate.setParent(context);
            return this;
        }

        @Override
        public SpanBuilder setNoParent() {
            parent = Context.root();
            delegate.setNoParent();
            return this;
        }

        @Override
        public SpanBuilder addLink(SpanContext spanContext) {
            delegate.addLink(spanContext);
            return this;
        }

        @Override
        public SpanBuilder addLink(SpanContext spanContext, Attributes attributes) {
            delegate.addLink(spanContext, attributes);
            return this;
        }

        @Override
        public SpanBuilder setAttribute(String key, String value) {
            delegate.setAttribute(key, value);
            if (LEGACY_DB_NAME.equals(key)) {
                delegate.setAttribute(DB_NAMESPACE, value);
            }
            return this;
        }

        @Override
        public SpanBuilder setAttribute(String key, long value) {
            delegate.setAttribute(key, value);
            return this;
        }

        @Override
        public SpanBuilder setAttribute(String key, double value) {
            delegate.setAttribute(key, value);
            return this;
        }

        @Override
        public SpanBuilder setAttribute(String key, boolean value) {
            delegate.setAttribute(key, value);
            return this;
        }

        @Override
        public <T> SpanBuilder setAttribute(AttributeKey<T> key, T value) {
            delegate.setAttribute(key, value);
            if (LEGACY_DB_NAME.equals(key.getKey()) && value instanceof String name) {
                delegate.setAttribute(DB_NAMESPACE, name);
            }
            return this;
        }

        @Override
        public SpanBuilder setSpanKind(SpanKind spanKind) {
            delegate.setSpanKind(spanKind);
            return this;
        }

        @Override
        public SpanBuilder setStartTimestamp(long startTimestamp, TimeUnit unit) {
            delegate.setStartTimestamp(startTimestamp, unit);
            return this;
        }

        @Override
        public SpanBuilder setStartTimestamp(Instant startTimestamp) {
            delegate.setStartTimestamp(startTimestamp);
            return this;
        }

        @Override
        public Span startSpan() {
            var parentContext = Span.fromContext(parent).getSpanContext();
            if (!parentContext.isValid() || !parentContext.isSampled()) {
                return Span.getInvalid();
            }
            return delegate.startSpan();
        }
    }
}

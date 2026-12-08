package io.cartogra.web.tracing;

import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.handler.DefaultTracingObservationHandler;
import io.micrometer.tracing.handler.PropagatingReceiverTracingObservationHandler;
import io.micrometer.tracing.handler.PropagatingSenderTracingObservationHandler;
import io.micrometer.tracing.otel.bridge.OtelCurrentTraceContext;
import io.micrometer.tracing.otel.bridge.OtelPropagator;
import io.micrometer.tracing.otel.bridge.OtelTracer;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * An {@link ObservationRegistry} that turns observations into OTel spans kept in memory, for unit tests that
 * check the spans of an instrumented client without a collector.
 */
public final class SpanCapture implements AutoCloseable {

    private final List<SpanData> spans = new CopyOnWriteArrayList<>();
    private final SdkTracerProvider tracerProvider;
    private final Tracer tracer;
    private final OpenTelemetrySdk sdk;
    private final ObservationRegistry registry = ObservationRegistry.create();

    public SpanCapture() {
        SpanExporter exporter = new SpanExporter() {
            @Override
            public CompletableResultCode export(Collection<SpanData> batch) {
                spans.addAll(batch);
                return CompletableResultCode.ofSuccess();
            }

            @Override
            public CompletableResultCode flush() {
                return CompletableResultCode.ofSuccess();
            }

            @Override
            public CompletableResultCode shutdown() {
                return CompletableResultCode.ofSuccess();
            }
        };
        tracerProvider = SdkTracerProvider.builder().addSpanProcessor(SimpleSpanProcessor.create(exporter)).build();
        var propagators = ContextPropagators.create(TextMapPropagator.composite(W3CTraceContextPropagator.getInstance()));
        sdk = OpenTelemetrySdk.builder().setTracerProvider(tracerProvider).setPropagators(propagators).build();
        tracer = sdk.getTracer("test");
        var micrometerTracer = new OtelTracer(tracer, new OtelCurrentTraceContext(), _ -> { });
        var propagator = new OtelPropagator(propagators, tracer);
        registry.observationConfig().observationHandler(new ObservationHandler.FirstMatchingCompositeObservationHandler(
                new PropagatingReceiverTracingObservationHandler<>(micrometerTracer, propagator),
                new PropagatingSenderTracingObservationHandler<>(micrometerTracer, propagator),
                new DefaultTracingObservationHandler(micrometerTracer)));
    }

    public OpenTelemetry openTelemetry() {
        return sdk;
    }

    public ObservationRegistry registry() {
        return registry;
    }

    public Span startSpan(String name) {
        return tracer.spanBuilder(name).startSpan();
    }

    public List<SpanData> finishedSpans() {
        return List.copyOf(spans);
    }

    @Override
    public void close() {
        tracerProvider.close();
    }
}

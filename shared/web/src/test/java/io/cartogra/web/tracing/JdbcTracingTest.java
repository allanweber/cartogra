package io.cartogra.web.tracing;

import io.cartogra.web.tenant.TenantAwareDataSource;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationPredicate;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.sdk.trace.data.SpanData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JdbcTracingTest {

    private static final String URL =
            "jdbc:postgresql://postgres.cartogra.svc.cluster.local:5432/cartogra?currentSchema=registry";

    private SpanCapture capture;
    private DataSource raw;

    @BeforeEach
    void setUp() throws Exception {
        capture = new SpanCapture();
        var metaData = mock(DatabaseMetaData.class);
        when(metaData.getURL()).thenReturn(URL);
        var statement = mock(PreparedStatement.class);
        var connection = mock(Connection.class);
        when(connection.getMetaData()).thenReturn(metaData);
        when(connection.prepareStatement("SELECT 1")).thenReturn(statement);
        raw = mock(DataSource.class);
        when(raw.getConnection()).thenReturn(connection);
    }

    @AfterEach
    void tearDown() {
        capture.close();
    }

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(JdbcTracingAutoConfiguration.class))
                .withBean(OpenTelemetry.class, capture::openTelemetry)
                .withBean(DataSource.class, () -> raw);
    }

    private void runStatement(DataSource dataSource) throws Exception {
        try (var connection = dataSource.getConnection(); var statement = connection.prepareStatement("SELECT 1")) {
            statement.execute();
        }
    }

    @Test
    void statementInSampledTraceMakesClientSpanWithDatabaseAttributes() {
        runner().run(context -> {
            var parent = capture.startSpan("request");
            try (Scope _ = parent.makeCurrent()) {
                runStatement(context.getBean(DataSource.class));
            }
            parent.end();

            SpanData span = capture.finishedSpans().stream()
                    .filter(s -> s.getKind() == SpanKind.CLIENT).findFirst().orElseThrow();
            assertThat(span.getAttributes().asMap().toString())
                    .contains("db.system=postgresql", "server.address=postgres.cartogra.svc.cluster.local");
            assertThat(span.getAttributes().asMap().toString()).contains("db.namespace=cartogra");
            assertThat(span.getParentSpanId()).isEqualTo(parent.getSpanContext().getSpanId());
        });
    }

    @Test
    void statementWithoutParentMakesNoSpan() {
        runner().run(context -> {
            runStatement(context.getBean(DataSource.class));

            assertThat(capture.finishedSpans()).isEmpty();
        });
    }

    @Test
    void statementInNotSampledTraceMakesNoSpan() {
        runner().run(context -> {
            var notSampled = Span.wrap(SpanContext.create("0af7651916cd43dd8448eb211c80319c", "b7ad6b7169203331",
                    TraceFlags.getDefault(), TraceState.getDefault()));
            try (Scope _ = Context.current().with(notSampled).makeCurrent()) {
                runStatement(context.getBean(DataSource.class));
            }

            assertThat(capture.finishedSpans()).isEmpty();
        });
    }

    @Test
    void scheduledRunMakesNoSpanForItselfOrItsStatement() {
        runner().run(context -> {
            var registry = capture.registry();
            context.getBeansOfType(ObservationPredicate.class)
                    .values().forEach(registry.observationConfig()::observationPredicate);
            var dataSource = context.getBean(DataSource.class);

            Observation
                    .createNotStarted("tasks.scheduled.execution", registry).observe(() -> {
                        try {
                            runStatement(dataSource);
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                    });

            assertThat(capture.finishedSpans()).isEmpty();
        });
    }

    @Test
    void otherObservationsStayOn() {
        runner().run(context -> {
            var registry = capture.registry();
            context.getBeansOfType(ObservationPredicate.class)
                    .values().forEach(registry.observationConfig()::observationPredicate);

            Observation.createNotStarted("http.server.requests", registry).observe(() -> { });

            assertThat(capture.finishedSpans()).hasSize(1);
        });
    }

    @Test
    void switchOffLeavesTheDataSourceAlone() {
        runner().withPropertyValues("cartogra.tracing.jdbc.enabled=false").run(context ->
                assertThat(context.getBean(DataSource.class)).isSameAs(raw));
    }

    @Test
    void wrapperStillUnwrapsToTheTenantPool() {
        var pool = new TenantAwareDataSource();
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(JdbcTracingAutoConfiguration.class))
                .withBean(OpenTelemetry.class, capture::openTelemetry)
                .withBean(DataSource.class, () -> pool)
                .run(context -> assertThat(context.getBean(DataSource.class).unwrap(TenantAwareDataSource.class))
                        .isSameAs(pool));
    }
}

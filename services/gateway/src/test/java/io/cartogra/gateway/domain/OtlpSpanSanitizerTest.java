package io.cartogra.gateway.domain;

import io.cartogra.gateway.config.OtlpIntakeProperties;
import io.cartogra.gateway.domain.exception.OtlpIntakeException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OtlpSpanSanitizerTest {

    private static final String TRACE = "5b8efff798038103d269b633813fc60c";
    private static final String SPAN = "eee19b7ec3c1b174";

    private final UUID tenant = UUID.randomUUID();
    private final OtlpSpanSanitizer sanitizer = new OtlpSpanSanitizer(
            new OtlpIntakeProperties(4_194_304, 8_388_608, 5000, 4, Duration.ofSeconds(10), 524_288,
                    250_000, 2, Duration.ofSeconds(10)));

    private static IntakeBatch.Attribute string(String key, String value) {
        return new IntakeBatch.Attribute(key, IntakeBatch.Value.ofString(value));
    }

    private static IntakeBatch.Span span(String traceId, String spanId, String parentSpanId, int kind,
            IntakeBatch.Attribute... attributes) {
        return new IntakeBatch.Span(traceId, spanId, parentSpanId, kind, List.of(attributes));
    }

    private static IntakeBatch.Span validSpan(IntakeBatch.Attribute... attributes) {
        return span(TRACE, SPAN, "", 3, attributes);
    }

    private static IntakeBatch.Resource resource(IntakeBatch.Span span, IntakeBatch.Attribute... attributes) {
        return new IntakeBatch.Resource(List.of(attributes), List.of(span));
    }

    private static IntakeBatch.Resource ledger(IntakeBatch.Span span) {
        return resource(span, string("service.name", "ledger"));
    }

    private void assertFault(IntakeBatch batch, String messagePart) {
        assertThatThrownBy(() -> sanitizer.sanitize(batch, tenant))
                .isInstanceOfSatisfying(OtlpIntakeException.class, e -> {
                    assertThat(e.status()).isEqualTo(400);
                    assertThat(e.errorCode()).isEqualTo("OTLP_MALFORMED");
                    assertThat(e.getMessage()).contains(messagePart);
                });
    }

    @Test
    void keepsOnlyTheAllowlistAndSetsTheTenantOfTheKey() {
        var batch = new IntakeBatch(List.of(resource(
                validSpan(string("peer.service", "payments"), string("http.url", "https://x/?token=1"),
                        string("db.statement", "select 1"), string("http.request.method", "GET"),
                        new IntakeBatch.Attribute("messaging.destination.temporary", IntakeBatch.Value.ofBool(true))),
                string("service.name", "ledger"), string("telemetry.sdk.name", "opentelemetry"),
                string("cartogra.tenant.id", "other-tenant"))));

        SanitizedBatch result = sanitizer.sanitize(batch, tenant);

        assertThat(result.tenantId()).isEqualTo(tenant);
        assertThat(result.resources()).hasSize(1);
        assertThat(result.resources().getFirst().serviceName()).isEqualTo("ledger");
        var attributes = result.resources().getFirst().spans().getFirst().attributes();
        assertThat(attributes).extracting(IntakeBatch.Attribute::key)
                .containsExactly("peer.service", "http.request.method", "messaging.destination.temporary");
    }

    @Test
    void dropsResourcesWithoutSpansAndAcceptsAnEmptyRequest() {
        var noSpans = new IntakeBatch.Resource(List.of(), List.of());

        assertThat(sanitizer.sanitize(new IntakeBatch(List.of(noSpans)), tenant).isEmpty()).isTrue();
        assertThat(sanitizer.sanitize(new IntakeBatch(List.of()), tenant).isEmpty()).isTrue();
    }

    @Test
    void idFaultsGive400() {
        assertFault(new IntakeBatch(List.of(ledger(span("aa".repeat(15), SPAN, "", 3)))), "traceId must be 16 bytes");
        assertFault(new IntakeBatch(List.of(ledger(span("00".repeat(16), SPAN, "", 3)))), "traceId must not be all zero");
        assertFault(new IntakeBatch(List.of(ledger(span(TRACE, "00".repeat(8), "", 3)))), "spanId must not be all zero");
        assertFault(new IntakeBatch(List.of(ledger(span(TRACE, "aa".repeat(7), "", 3)))), "spanId must be 8 bytes");
        assertFault(new IntakeBatch(List.of(ledger(span(TRACE, SPAN, "aa".repeat(4), 3)))),
                "parentSpanId must be 8 bytes");
    }

    @Test
    void kindOutsideZeroToFiveGives400() {
        assertFault(new IntakeBatch(List.of(ledger(span(TRACE, SPAN, "", 9)))), "kind must be 0 to 5");
        assertFault(new IntakeBatch(List.of(ledger(span(TRACE, SPAN, "", -1)))), "kind must be 0 to 5");
    }

    @Test
    void resourceWithSpansNeedsAServiceName() {
        assertFault(new IntakeBatch(List.of(resource(validSpan()))), "service.name is required");
        assertFault(new IntakeBatch(List.of(resource(validSpan(), string("service.name", "  ")))),
                "service.name must not be blank");
        assertFault(new IntakeBatch(List.of(resource(validSpan(),
                new IntakeBatch.Attribute("service.name", IntakeBatch.Value.ofBool(true))))),
                "service.name must be a string");
    }

    @Test
    void allowlistedAttributeTypeLengthAndControlCharactersAreChecked() {
        assertFault(new IntakeBatch(List.of(ledger(validSpan(string("peer.service", "p".repeat(300)))))),
                "longer than 256");
        assertFault(new IntakeBatch(List.of(ledger(validSpan(string("peer.service", "pay\nments"))))),
                "control character");
        assertFault(new IntakeBatch(List.of(ledger(validSpan(
                new IntakeBatch.Attribute("peer.service", IntakeBatch.Value.other()))))), "peer.service must be a string");
        assertFault(new IntakeBatch(List.of(ledger(validSpan(
                string("messaging.destination.temporary", "true"))))), "must be a bool");
    }

    @Test
    void attributeThatIsNotAllowlistedIsNotCheckedAndNotAFault() {
        var batch = new IntakeBatch(List.of(ledger(validSpan(
                new IntakeBatch.Attribute("process.pid", IntakeBatch.Value.other()),
                string("http.url", "x".repeat(5000))))));

        assertThat(sanitizer.sanitize(batch, tenant).resources().getFirst().spans().getFirst().attributes()).isEmpty();
    }

    @Test
    void firstFaultWins() {
        var batch = new IntakeBatch(List.of(ledger(span("aa", SPAN, "", 9))));

        assertFault(batch, "traceId");
    }

    @Test
    void moreThanMaxSpansGives413() {
        List<IntakeBatch.Span> spans = new ArrayList<>();
        for (int i = 0; i < 5001; i++) {
            spans.add(validSpan());
        }
        var batch = new IntakeBatch(List.of(new IntakeBatch.Resource(
                List.of(string("service.name", "ledger")), spans)));

        assertThatThrownBy(() -> sanitizer.sanitize(batch, tenant))
                .isInstanceOfSatisfying(OtlpIntakeException.class, e -> {
                    assertThat(e.status()).isEqualTo(413);
                    assertThat(e.errorCode()).isEqualTo("OTLP_TOO_LARGE");
                });
    }
}

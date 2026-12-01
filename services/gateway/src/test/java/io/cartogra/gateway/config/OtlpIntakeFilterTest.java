package io.cartogra.gateway.config;

import io.cartogra.gateway.domain.ApiKey;
import io.cartogra.gateway.domain.IntakeLimit;
import io.cartogra.gateway.infrastructure.security.ApiKeyAuthentication;
import io.cartogra.gateway.infrastructure.tracing.TraceContext;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OtlpIntakeFilterTest {

    private final UUID tenant = UUID.randomUUID();
    private final RateLimiter rateLimiter = mock(RateLimiter.class);
    private final TraceContext traceContext = mock(TraceContext.class);
    private final FilterChain chain = mock(FilterChain.class);
    private OtlpIntakeFilter filter;

    @BeforeEach
    void setUp() {
        when(rateLimiter.enabled()).thenReturn(true);
        when(rateLimiter.consume(anyString(), anyString(), anyDouble(), anyInt(), anyBoolean())).thenReturn(true);
        when(traceContext.currentTraceId()).thenReturn("0".repeat(32));
        filter = filter(1, 4);
    }

    private OtlpIntakeFilter filter(int maxConcurrent, int maxConcurrentPerTenant) {
        return new OtlpIntakeFilter(rateLimiter,
                new OtlpIntakeProperties(4_194_304, 8_388_608, 5000, maxConcurrent, Duration.ofSeconds(10), 524_288,
                        250_000, maxConcurrentPerTenant, Duration.ofSeconds(10)),
                JsonMapper.builder().build(), traceContext);
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateKey(UUID tenantId, IntakeLimit limit) {
        var key = new ApiKey(UUID.randomUUID(), tenantId, Set.of("spans:write"), limit);
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new ApiKeyAuthentication(key));
        SecurityContextHolder.setContext(context);
    }

    private static MockHttpServletRequest otlp() {
        return new MockHttpServletRequest("POST", ApiKeyAllowlist.OTLP_TRACES_PATH);
    }

    @Test
    void appliesTenantBucketAndParallelLimit() throws Exception {
        authenticateKey(tenant, new IntakeLimit(4_320_000, 100));
        AtomicReference<MockHttpServletResponse> inner = new AtomicReference<>(new MockHttpServletResponse());
        doAnswer(inv -> {
            filter.doFilter(otlp(), inner.get(), chain);
            return null;
        }).doNothing().when(chain).doFilter(any(), any());

        var outer = new MockHttpServletResponse();
        filter.doFilter(otlp(), outer, chain);

        verify(rateLimiter, times(2)).consume("tenant:" + tenant, "otlp", 50.0, 100, false);
        assertThat(outer.getStatus()).isEqualTo(200);
        assertThat(inner.get().getStatus()).isEqualTo(503);
        assertThat(inner.get().getHeader("Retry-After")).isEqualTo("1");
        assertThat(inner.get().getContentAsString()).contains("SERVICE_UNAVAILABLE");
        verify(chain, times(1)).doFilter(any(), any());
    }

    @Test
    void oneTenantAtItsParallelLimitDoesNotBlockAnotherTenant() throws Exception {
        filter = filter(4, 1);
        UUID other = UUID.randomUUID();
        var limit = new IntakeLimit(4_320_000, 100);
        var sameTenant = new MockHttpServletResponse();
        var otherTenant = new MockHttpServletResponse();
        doAnswer(inv -> {
            authenticateKey(tenant, limit);
            filter.doFilter(otlp(), sameTenant, chain);
            authenticateKey(other, limit);
            filter.doFilter(otlp(), otherTenant, chain);
            return null;
        }).doNothing().when(chain).doFilter(any(), any());

        authenticateKey(tenant, limit);
        var first = new MockHttpServletResponse();
        filter.doFilter(otlp(), first, chain);

        assertThat(first.getStatus()).isEqualTo(200);
        assertThat(sameTenant.getStatus()).isEqualTo(503);
        assertThat(otherTenant.getStatus()).isEqualTo(200);
        verify(chain, times(2)).doFilter(any(), any());
    }

    @Test
    void tenantPermitIsGivenBackWhenTheGatewayIsBusy() throws Exception {
        filter = filter(1, 1);
        UUID other = UUID.randomUUID();
        var limit = new IntakeLimit(4_320_000, 100);
        var blocked = new MockHttpServletResponse();
        doAnswer(inv -> {
            authenticateKey(other, limit);
            filter.doFilter(otlp(), blocked, chain);
            return null;
        }).doNothing().when(chain).doFilter(any(), any());

        authenticateKey(tenant, limit);
        filter.doFilter(otlp(), new MockHttpServletResponse(), chain);
        authenticateKey(other, limit);
        var later = new MockHttpServletResponse();
        filter.doFilter(otlp(), later, chain);

        assertThat(blocked.getStatus()).isEqualTo(503);
        assertThat(later.getStatus()).isEqualTo(200);
    }

    @Test
    void emptyTenantBucketGives429BeforeTheBodyIsRead() throws Exception {
        authenticateKey(tenant, new IntakeLimit(100, 10));
        when(rateLimiter.consume("tenant:" + tenant, "otlp", 100 / 86_400.0, 10, false)).thenReturn(false);

        filter.doFilter(otlp(), new MockHttpServletResponse(), chain);

        verify(rateLimiter).write429(any(), eq(RateLimiter.retryAfterSeconds(100 / 86_400.0)));
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void twoKeysOfOneTenantUseOneBucketAndNoKeyBucket() throws Exception {
        var limit = new IntakeLimit(100, 10);
        authenticateKey(tenant, limit);
        filter.doFilter(otlp(), new MockHttpServletResponse(), chain);
        authenticateKey(tenant, limit);
        filter.doFilter(otlp(), new MockHttpServletResponse(), chain);

        verify(rateLimiter, times(2)).consume(eq("tenant:" + tenant), eq("otlp"), anyDouble(), eq(10), eq(false));
        verify(rateLimiter, never()).consume(org.mockito.ArgumentMatchers.startsWith("apikey:"), anyString(),
                anyDouble(), anyInt(), anyBoolean());
    }

    @Test
    void permitIsGivenBackAfterAnException() throws Exception {
        authenticateKey(tenant, new IntakeLimit(100, 10));
        doThrow(new IllegalStateException("boom")).doNothing().when(chain).doFilter(any(), any());

        assertThatThrownBy(() -> filter.doFilter(otlp(), new MockHttpServletResponse(), chain))
                .isInstanceOf(IllegalStateException.class);
        var second = new MockHttpServletResponse();
        filter.doFilter(otlp(), second, chain);

        assertThat(second.getStatus()).isEqualTo(200);
        verify(chain, times(2)).doFilter(any(), any());
    }

    @Test
    void trailingSlashIsTheSamePathAndOtherPathsAreSkipped() throws Exception {
        authenticateKey(tenant, new IntakeLimit(100, 10));

        filter.doFilter(new MockHttpServletRequest("POST", ApiKeyAllowlist.OTLP_TRACES_PATH + "/"),
                new MockHttpServletResponse(), chain);
        verify(rateLimiter, times(1)).consume(anyString(), anyString(), anyDouble(), anyInt(), anyBoolean());

        filter.doFilter(new MockHttpServletRequest("POST", "/api/v1/contracts/check"),
                new MockHttpServletResponse(), chain);
        verify(rateLimiter, times(1)).consume(anyString(), anyString(), anyDouble(), anyInt(), anyBoolean());
        verify(chain, times(2)).doFilter(any(), any());
    }

    @Test
    void tenantPermitEntryIsRemovedWhenIdle() throws Exception {
        var limit = new IntakeLimit(4_320_000, 100);
        authenticateKey(tenant, limit);
        AtomicInteger trackedWhileOpen = new AtomicInteger();
        doAnswer(inv -> {
            trackedWhileOpen.set(filter.trackedTenants());
            return null;
        }).when(chain).doFilter(any(), any());

        filter.doFilter(otlp(), new MockHttpServletResponse(), chain);

        assertThat(trackedWhileOpen).hasValue(1);
        assertThat(filter.trackedTenants()).isZero();
    }

    @Test
    void tenantPermitEntryIsRemovedWhenTheChainFails() throws Exception {
        authenticateKey(tenant, new IntakeLimit(4_320_000, 100));
        doThrow(new IllegalStateException("fault")).when(chain).doFilter(any(), any());

        assertThatThrownBy(() -> filter.doFilter(otlp(), new MockHttpServletResponse(), chain))
                .isInstanceOf(IllegalStateException.class);

        assertThat(filter.trackedTenants()).isZero();
    }

    @Test
    void parallelLimitHoldsUnderConcurrency() throws Exception {
        filter = filter(100, 2);
        var limit = new IntakeLimit(4_320_000, 100);
        int requests = 24;
        AtomicInteger open = new AtomicInteger();
        AtomicInteger maxOpen = new AtomicInteger();
        doAnswer(inv -> {
            maxOpen.accumulateAndGet(open.incrementAndGet(), Math::max);
            Thread.sleep(20);
            open.decrementAndGet();
            return null;
        }).when(chain).doFilter(any(), any());
        CountDownLatch start = new CountDownLatch(1);
        List<MockHttpServletResponse> responses = new ArrayList<>();
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < requests; i++) {
            var response = new MockHttpServletResponse();
            responses.add(response);
            threads.add(Thread.ofPlatform().start(() -> {
                authenticateKey(tenant, limit);
                try {
                    start.await();
                    filter.doFilter(otlp(), response, chain);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));
        }
        start.countDown();
        for (Thread thread : threads) {
            thread.join();
        }

        assertThat(maxOpen.get()).isLessThanOrEqualTo(2);
        assertThat(responses).extracting(MockHttpServletResponse::getStatus).contains(200).containsOnly(200, 503);
        assertThat(filter.trackedTenants()).isZero();
    }
}

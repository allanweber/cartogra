package io.cartogra.gateway.config;

import io.cartogra.common.api.ApiError;
import io.cartogra.common.api.ApiErrorResponse;
import io.cartogra.common.api.ErrorCodes;
import io.cartogra.gateway.domain.IntakeLimit;
import io.cartogra.gateway.infrastructure.security.ApiKeyAuthentication;
import io.cartogra.gateway.infrastructure.tracing.TraceContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Protects the OTLP intake before the gateway reads the body. It runs after {@link ApiKeyAuthenticationFilter}
 * and only on the OTLP path. First it takes one token from the Intake Limit bucket of the tenant, which all
 * keys of the tenant share (429 when the bucket is empty). Then it takes a permit of the parallel limit of the
 * tenant and a permit of the parallel limit of the gateway, without a wait (503 when no permit is free). The
 * limit of the tenant keeps one tenant from taking all permits of the gateway. It gives the permits back when the
 * request ends.
 */
@Component
public class OtlpIntakeFilter extends OncePerRequestFilter {

    static final String BUCKET_SUFFIX = "otlp";

    private final RateLimiter rateLimiter;
    private final ObjectMapper objectMapper;
    private final TraceContext traceContext;
    private final Semaphore permits;
    private final int permitsPerTenant;
    private final Map<UUID, Integer> tenantPermits = new ConcurrentHashMap<>();

    public OtlpIntakeFilter(RateLimiter rateLimiter, OtlpIntakeProperties props, ObjectMapper objectMapper,
            TraceContext traceContext) {
        this.rateLimiter = rateLimiter;
        this.objectMapper = objectMapper;
        this.traceContext = traceContext;
        this.permits = new Semaphore(props.maxConcurrent());
        this.permitsPerTenant = props.maxConcurrentPerTenant();
    }

    /** True when the request is a call to the OTLP trace intake (one trailing slash is ignored). */
    public static boolean isOtlpPath(HttpServletRequest request) {
        return ApiKeyAllowlist.OTLP_TRACES_PATH.equals(stripTrailingSlash(request.getRequestURI()));
    }

    private static String stripTrailingSlash(String path) {
        return path.length() > 1 && path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !isOtlpPath(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if (!(SecurityContextHolder.getContext().getAuthentication() instanceof ApiKeyAuthentication auth)) {
            filterChain.doFilter(request, response);
            return;
        }
        IntakeLimit limit = auth.getPrincipal().intakeLimit();
        if (rateLimiter.enabled() && !rateLimiter.consume("tenant:" + auth.getTenantId(), BUCKET_SUFFIX,
                limit.refillPerSecond(), limit.burst(), false)) {
            rateLimiter.write429(response, RateLimiter.retryAfterSeconds(limit.refillPerSecond()));
            return;
        }
        UUID tenantId = auth.getTenantId();
        if (!acquireTenantPermit(tenantId)) {
            writeBusy(response);
            return;
        }
        try {
            if (!permits.tryAcquire()) {
                writeBusy(response);
                return;
            }
            try {
                filterChain.doFilter(request, response);
            } finally {
                permits.release();
            }
        } finally {
            releaseTenantPermit(tenantId);
        }
    }

    /**
     * Counts the open requests of the tenant in the map. The map removes the entry when the count is 0, so
     * it holds only the tenants with an open request. Each change is one atomic step of the map.
     */
    private boolean acquireTenantPermit(UUID tenantId) {
        AtomicBoolean acquired = new AtomicBoolean();
        tenantPermits.compute(tenantId, (_, open) -> {
            int count = open == null ? 0 : open;
            if (count >= permitsPerTenant) {
                return open;
            }
            acquired.set(true);
            return count + 1;
        });
        return acquired.get();
    }

    private void releaseTenantPermit(UUID tenantId) {
        tenantPermits.computeIfPresent(tenantId, (_, open) -> open <= 1 ? null : open - 1);
    }

    int trackedTenants() {
        return tenantPermits.size();
    }

    private void writeBusy(HttpServletResponse response) throws IOException {
        String traceId = traceContext.currentTraceId();
        ApiErrorResponse body = new ApiErrorResponse(
            ApiError.of(ErrorCodes.SERVICE_UNAVAILABLE, "The intake is busy. Send the request again."), traceId);
        response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader("X-Trace-Id", traceId);
        response.setHeader("Retry-After", "1");
        response.getOutputStream().write(objectMapper.writeValueAsBytes(body));
    }
}

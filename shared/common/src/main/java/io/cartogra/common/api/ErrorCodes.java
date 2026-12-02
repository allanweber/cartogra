package io.cartogra.common.api;

public final class ErrorCodes {
    private ErrorCodes() {}

    public static final String BAD_REQUEST      = "BAD_REQUEST";
    public static final String NOT_FOUND        = "NOT_FOUND";
    public static final String VALIDATION_ERROR = "VALIDATION_ERROR";
    public static final String CONFLICT         = "CONFLICT";
    public static final String UNAUTHORIZED     = "UNAUTHORIZED";
    public static final String FORBIDDEN        = "FORBIDDEN";
    public static final String SIGNUP_DISABLED  = "SIGNUP_DISABLED";
    public static final String RATE_LIMITED     = "RATE_LIMITED";
    public static final String INTERNAL_ERROR          = "INTERNAL_ERROR";
    public static final String SCM_PROVIDER_ERROR      = "SCM_PROVIDER_ERROR";
    public static final String SCM_PROVIDER_NOT_SUPPORTED = "SCM_PROVIDER_NOT_SUPPORTED";
    public static final String SYNC_JOB_NOT_FOUND          = "SYNC_JOB_NOT_FOUND";
    public static final String INVALID_HEALTH_ENDPOINT      = "INVALID_HEALTH_ENDPOINT";
    public static final String WEBHOOK_SIGNATURE_INVALID     = "WEBHOOK_SIGNATURE_INVALID";
    public static final String WEBHOOK_CONNECTION_NOT_FOUND  = "WEBHOOK_CONNECTION_NOT_FOUND";
    public static final String SERVICE_UNAVAILABLE           = "SERVICE_UNAVAILABLE";
    public static final String PLAN_LIMIT_EXCEEDED           = "PLAN_LIMIT_EXCEEDED";
    public static final String SELF_DEPENDENCY                = "SELF_DEPENDENCY";
    public static final String INVALID_DRIFT_ACTION           = "INVALID_DRIFT_ACTION";
    public static final String DRIFT_ALREADY_RESOLVED         = "DRIFT_ALREADY_RESOLVED";
    public static final String DRIFT_NO_LONGER_OBSERVED       = "DRIFT_NO_LONGER_OBSERVED";
    public static final String UNRESOLVED_SPAN_SERVICE_ALREADY_RESOLVED = "UNRESOLVED_SPAN_SERVICE_ALREADY_RESOLVED";
    public static final String INVALID_SPEC                   = "INVALID_SPEC";
    public static final String API_KEY_NOT_FOUND              = "API_KEY_NOT_FOUND";
    public static final String SERVICE_NOT_FOUND              = "SERVICE_NOT_FOUND";
    public static final String SERVICE_AMBIGUOUS              = "SERVICE_AMBIGUOUS";
    public static final String BASELINE_NOT_FOUND             = "BASELINE_NOT_FOUND";
    public static final String OTLP_MALFORMED                 = "OTLP_MALFORMED";
    public static final String OTLP_TOO_LARGE                 = "OTLP_TOO_LARGE";
    public static final String OTLP_UNSUPPORTED_MEDIA_TYPE    = "OTLP_UNSUPPORTED_MEDIA_TYPE";
    public static final String OTLP_TIMEOUT                   = "OTLP_TIMEOUT";
}

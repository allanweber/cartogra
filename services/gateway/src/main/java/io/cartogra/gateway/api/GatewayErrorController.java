package io.cartogra.gateway.api;

import io.cartogra.common.api.ApiError;
import io.cartogra.common.api.ApiErrorResponse;
import io.cartogra.common.api.ErrorCodes;
import io.cartogra.gateway.config.ApiKeyAllowlist;
import io.cartogra.gateway.domain.exception.OtlpIntakeException;
import io.cartogra.gateway.infrastructure.tracing.TraceContext;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Writes the standard error envelope for each ERROR dispatch of the servlet container, for example the
 * 408 of a stalled body. The body holds only the code and a fixed message, never the text of an exception
 * that is not an {@link OtlpIntakeException}.
 */
@RestController
public class GatewayErrorController implements ErrorController {

    private final TraceContext traceContext;

    public GatewayErrorController(TraceContext traceContext) {
        this.traceContext = traceContext;
    }

    @RequestMapping("${server.error.path:/error}")
    public ResponseEntity<ApiErrorResponse> error(HttpServletRequest request) {
        String traceId = traceContext.currentTraceId();
        OtlpIntakeException intake = findIntakeException(request.getAttribute(RequestDispatcher.ERROR_EXCEPTION));
        if (intake != null) {
            return respond(intake.status(), intake.errorCode(), intake.getMessage(), traceId);
        }
        HttpStatus status = resolveStatus(request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE));
        Object uri = request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);
        if (status == HttpStatus.REQUEST_TIMEOUT && isOtlpPath(uri)) {
            return respond(status.value(), ErrorCodes.OTLP_TIMEOUT, "The request body did not arrive in time", traceId);
        }
        return respond(status.value(), codeOf(status), status.getReasonPhrase(), traceId);
    }

    private static ResponseEntity<ApiErrorResponse> respond(int status, String code, String message, String traceId) {
        return ResponseEntity.status(status)
                .header("X-Trace-Id", traceId)
                .body(new ApiErrorResponse(ApiError.of(code, message), traceId));
    }

    private static OtlpIntakeException findIntakeException(Object attribute) {
        Throwable current = attribute instanceof Throwable throwable ? throwable : null;
        for (int depth = 0; current != null && depth < 8; depth++) {
            if (current instanceof OtlpIntakeException intake) {
                return intake;
            }
            current = current.getCause();
        }
        return null;
    }

    private static HttpStatus resolveStatus(Object attribute) {
        if (attribute instanceof Integer code) {
            HttpStatus resolved = HttpStatus.resolve(code);
            if (resolved != null && resolved.value() >= 400) {
                return resolved;
            }
        }
        return HttpStatus.INTERNAL_SERVER_ERROR;
    }

    private static boolean isOtlpPath(Object uri) {
        if (!(uri instanceof String path)) {
            return false;
        }
        return path.equals(ApiKeyAllowlist.OTLP_TRACES_PATH) || path.equals(ApiKeyAllowlist.OTLP_TRACES_PATH + "/");
    }

    private static String codeOf(HttpStatus status) {
        return switch (status) {
            case UNAUTHORIZED -> ErrorCodes.UNAUTHORIZED;
            case FORBIDDEN -> ErrorCodes.FORBIDDEN;
            case NOT_FOUND -> ErrorCodes.NOT_FOUND;
            case CONFLICT -> ErrorCodes.CONFLICT;
            case TOO_MANY_REQUESTS -> ErrorCodes.RATE_LIMITED;
            case SERVICE_UNAVAILABLE -> ErrorCodes.SERVICE_UNAVAILABLE;
            default -> status.is4xxClientError() ? ErrorCodes.BAD_REQUEST : ErrorCodes.INTERNAL_ERROR;
        };
    }
}

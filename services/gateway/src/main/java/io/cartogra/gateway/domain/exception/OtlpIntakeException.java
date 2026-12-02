package io.cartogra.gateway.domain.exception;

import io.cartogra.common.api.ErrorCodes;
import org.jspecify.annotations.Nullable;

/**
 * A fault of the OTLP intake. The status is the HTTP status of the answer. A retryable fault (503) carries the
 * seconds for the {@code Retry-After} header.
 */
public class OtlpIntakeException extends RuntimeException {

    private final int status;
    private final String errorCode;
    private final @Nullable Long retryAfterSeconds;

    public OtlpIntakeException(int status, String errorCode, String message) {
        this(status, errorCode, message, null, null);
    }

    public OtlpIntakeException(int status, String errorCode, String message, @Nullable Long retryAfterSeconds,
            @Nullable Throwable cause) {
        super(message, cause);
        this.status = status;
        this.errorCode = errorCode;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    /** The request is not valid OTLP (400). The client must not send it again. */
    public static OtlpIntakeException malformed(String message) {
        return new OtlpIntakeException(400, ErrorCodes.OTLP_MALFORMED, message);
    }

    public static OtlpIntakeException malformed(String message, Throwable cause) {
        return new OtlpIntakeException(400, ErrorCodes.OTLP_MALFORMED, message, null, cause);
    }

    /** The request is above a size or count limit (413). */
    public static OtlpIntakeException tooLarge(String message) {
        return new OtlpIntakeException(413, ErrorCodes.OTLP_TOO_LARGE, message);
    }

    /** The content type or the content encoding is not supported (415). */
    public static OtlpIntakeException unsupportedMediaType(String message) {
        return new OtlpIntakeException(415, ErrorCodes.OTLP_UNSUPPORTED_MEDIA_TYPE, message);
    }

    /** The body did not arrive before the read deadline (408). */
    public static OtlpIntakeException timeout(String message) {
        return new OtlpIntakeException(408, ErrorCodes.OTLP_TIMEOUT, message);
    }

    /** The gateway cannot take the batch now (503). The OTel SDK sends the request again. */
    public static OtlpIntakeException unavailable(String message, long retryAfterSeconds, @Nullable Throwable cause) {
        return new OtlpIntakeException(503, ErrorCodes.SERVICE_UNAVAILABLE, message, retryAfterSeconds, cause);
    }

    public int status() {
        return status;
    }

    public String errorCode() {
        return errorCode;
    }

    public @Nullable Long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}

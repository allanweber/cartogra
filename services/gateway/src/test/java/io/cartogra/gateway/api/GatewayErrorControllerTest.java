package io.cartogra.gateway.api;

import io.cartogra.common.api.ApiErrorResponse;
import io.cartogra.common.api.ErrorCodes;
import io.cartogra.gateway.domain.exception.OtlpIntakeException;
import io.cartogra.gateway.infrastructure.tracing.TraceContext;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class GatewayErrorControllerTest {

    private static final String TRACE_ID = "a3f1c8d2a3f1c8d2a3f1c8d2a3f1c8d2";

    private final TraceContext traceContext = new TraceContext() {
        @Override
        public String currentTraceId() {
            return TRACE_ID;
        }
    };
    private final GatewayErrorController controller = new GatewayErrorController(traceContext);

    private static MockHttpServletRequest errorRequest(int status, String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/error");
        request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, status);
        request.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, uri);
        return request;
    }

    @Test
    void timeoutOnOtlpPathGivesOtlpTimeoutEnvelope() {
        ResponseEntity<ApiErrorResponse> response =
                controller.error(errorRequest(408, "/api/otlp/v1/traces"));

        assertThat(response.getStatusCode().value()).isEqualTo(408);
        assertThat(response.getHeaders().getFirst("X-Trace-Id")).isEqualTo(TRACE_ID);
        assertThat(response.getBody().traceId()).isEqualTo(TRACE_ID);
        assertThat(response.getBody().error().code()).isEqualTo(ErrorCodes.OTLP_TIMEOUT);
    }

    @Test
    void timeoutElsewhereGivesGenericCodeAndKeepsStatus() {
        ResponseEntity<ApiErrorResponse> response = controller.error(errorRequest(408, "/api/v1/registry/services"));

        assertThat(response.getStatusCode().value()).isEqualTo(408);
        assertThat(response.getBody().error().code()).isEqualTo(ErrorCodes.BAD_REQUEST);
    }

    @Test
    void serverErrorGivesInternalErrorWithoutExceptionText() {
        MockHttpServletRequest request = errorRequest(500, "/api/v1/registry/services");
        request.setAttribute(RequestDispatcher.ERROR_EXCEPTION, new ServletException("secret detail"));

        ResponseEntity<ApiErrorResponse> response = controller.error(request);

        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getBody().error().code()).isEqualTo(ErrorCodes.INTERNAL_ERROR);
        assertThat(response.getBody().error().message()).doesNotContain("secret");
    }

    @Test
    void notFoundGivesNotFoundCode() {
        ResponseEntity<ApiErrorResponse> response = controller.error(errorRequest(404, "/nothing"));

        assertThat(response.getStatusCode().value()).isEqualTo(404);
        assertThat(response.getBody().error().code()).isEqualTo(ErrorCodes.NOT_FOUND);
    }

    @Test
    void intakeExceptionInTheCauseChainWinsOverTheStatus() {
        MockHttpServletRequest request = errorRequest(500, "/api/otlp/v1/traces");
        request.setAttribute(RequestDispatcher.ERROR_EXCEPTION,
                new ServletException(OtlpIntakeException.tooLarge("Too many spans")));

        ResponseEntity<ApiErrorResponse> response = controller.error(request);

        assertThat(response.getStatusCode().value()).isEqualTo(413);
        assertThat(response.getBody().error().code()).isEqualTo(ErrorCodes.OTLP_TOO_LARGE);
    }

    @Test
    void missingStatusAttributeGives500() {
        ResponseEntity<ApiErrorResponse> response = controller.error(new MockHttpServletRequest("GET", "/error"));

        assertThat(response.getStatusCode().value()).isEqualTo(500);
    }
}

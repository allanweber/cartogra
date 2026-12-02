package io.cartogra.gateway.api;

import io.cartogra.gateway.config.ApiKeyAllowlist;
import io.cartogra.gateway.domain.ApiKey;
import io.cartogra.gateway.domain.OtlpIntakeService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * The OTLP/HTTP trace endpoint. The answer to a success is the empty {@code ExportTraceServiceResponse} in the
 * content type of the request, not the gateway envelope, because the OTel SDKs expect the OTLP response. An
 * error uses the envelope.
 */
@RestController
public class OtlpIntakeController {

    private static final byte[] EMPTY_JSON = "{}".getBytes(StandardCharsets.UTF_8);
    private static final byte[] EMPTY_PROTOBUF = new byte[0];

    private final OtlpIntakeService service;

    public OtlpIntakeController(OtlpIntakeService service) {
        this.service = service;
    }

    @PostMapping({ApiKeyAllowlist.OTLP_TRACES_PATH, ApiKeyAllowlist.OTLP_TRACES_PATH + "/"})
    public ResponseEntity<byte[]> exportTraces(
            @AuthenticationPrincipal ApiKey key,
            @RequestHeader(value = HttpHeaders.CONTENT_TYPE, required = false) String contentType,
            @RequestHeader(value = HttpHeaders.CONTENT_ENCODING, required = false) String contentEncoding,
            @RequestHeader(value = HttpHeaders.CONTENT_LENGTH, defaultValue = "-1") long contentLength,
            InputStream body) {
        service.accept(key, contentType, contentEncoding, contentLength, body);
        boolean json = contentType != null && contentType.toLowerCase(Locale.ROOT).startsWith("application/json");
        return ResponseEntity.ok()
                .contentType(json ? MediaType.APPLICATION_JSON : MediaType.parseMediaType("application/x-protobuf"))
                .body(json ? EMPTY_JSON : EMPTY_PROTOBUF);
    }
}

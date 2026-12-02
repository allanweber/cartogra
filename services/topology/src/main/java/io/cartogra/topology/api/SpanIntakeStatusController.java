package io.cartogra.topology.api;

import io.cartogra.common.api.ApiResponse;
import io.cartogra.topology.api.dto.SpanIntakeStatusResponse;
import io.cartogra.topology.domain.SpanIntakeStatusService;
import io.cartogra.web.api.TracedResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/span-intake")
public class SpanIntakeStatusController {

    private final SpanIntakeStatusService statusService;

    public SpanIntakeStatusController(SpanIntakeStatusService statusService) {
        this.statusService = statusService;
    }

    @GetMapping("/status")
    public ResponseEntity<ApiResponse<SpanIntakeStatusResponse>> status(@RequestHeader("X-Tenant-Id") UUID tenantId) {
        return TracedResponse.ok(SpanIntakeStatusResponse.from(statusService.status(tenantId)));
    }
}

package io.cartogra.ingestion.api;

import io.cartogra.common.api.ApiResponse;
import io.cartogra.common.identity.Actor;
import io.cartogra.ingestion.api.dto.MonorepoServicesRequest;
import io.cartogra.ingestion.api.dto.MonorepoServicesResponse;
import io.cartogra.ingestion.domain.MonorepoServiceService;
import io.cartogra.web.api.TracedResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/monorepo-services")
public class MonorepoServiceController {

    private final MonorepoServiceService service;

    public MonorepoServiceController(MonorepoServiceService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<MonorepoServicesResponse>> get(@RequestHeader("X-Tenant-Id") UUID tenantId) {
        return TracedResponse.ok(MonorepoServicesResponse.from(service.get(tenantId)));
    }

    @PutMapping
    public ResponseEntity<ApiResponse<MonorepoServicesResponse>> update(
            @RequestHeader("X-Tenant-Id") UUID tenantId,
            @AuthenticationPrincipal Actor actor,
            @RequestBody MonorepoServicesRequest request) {
        return TracedResponse.ok(MonorepoServicesResponse.from(service.update(tenantId, actor, request)));
    }
}

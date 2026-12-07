package io.cartogra.contract.api;

import io.cartogra.common.api.ApiResponse;
import io.cartogra.contract.api.dto.SpecProblemResponse;
import io.cartogra.contract.domain.SpecDiscoveryService;
import io.cartogra.web.api.TracedResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
public class SpecDiscoveryController {

    private final SpecDiscoveryService specDiscoveryService;

    public SpecDiscoveryController(SpecDiscoveryService specDiscoveryService) {
        this.specDiscoveryService = specDiscoveryService;
    }

    @GetMapping("/discovery-problems")
    public ResponseEntity<ApiResponse<List<SpecProblemResponse>>> problems(@RequestHeader("X-Tenant-Id") UUID tenantId) {
        return TracedResponse.ok(specDiscoveryService.problems(tenantId).stream().map(SpecProblemResponse::from).toList());
    }
}

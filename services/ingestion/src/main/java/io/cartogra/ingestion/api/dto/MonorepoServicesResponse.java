package io.cartogra.ingestion.api.dto;

import io.cartogra.ingestion.domain.MonorepoService;

import java.util.List;

public record MonorepoServicesResponse(List<MonorepoServiceDto> services) {

    public static MonorepoServicesResponse from(List<MonorepoService> services) {
        return new MonorepoServicesResponse(services.stream().map(MonorepoServiceDto::from).toList());
    }
}

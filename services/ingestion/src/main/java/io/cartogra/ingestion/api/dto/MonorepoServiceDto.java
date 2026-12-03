package io.cartogra.ingestion.api.dto;

import io.cartogra.ingestion.domain.MonorepoService;
import org.jspecify.annotations.Nullable;

public record MonorepoServiceDto(
        @Nullable String repository,
        @Nullable String folder,
        @Nullable String serviceName,
        @Nullable String specPath) {

    public static MonorepoServiceDto from(MonorepoService service) {
        return new MonorepoServiceDto(service.repository(), service.folder(), service.serviceName(),
                service.specPath());
    }
}

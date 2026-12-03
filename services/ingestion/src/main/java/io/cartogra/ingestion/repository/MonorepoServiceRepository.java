package io.cartogra.ingestion.repository;

import io.cartogra.ingestion.domain.MonorepoService;

import java.util.List;
import java.util.UUID;

public interface MonorepoServiceRepository {

    /** The rows of the tenant, in their saved order. */
    List<MonorepoService> findAll(UUID tenantId);

    /** Replaces the whole list of the tenant. */
    void replaceAll(UUID tenantId, List<MonorepoService> services);
}

package io.cartogra.ingestion.infrastructure.jdbc;

import io.cartogra.ingestion.domain.MonorepoService;
import io.cartogra.ingestion.repository.MonorepoServiceRepository;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public class JdbcMonorepoServiceRepository implements MonorepoServiceRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcMonorepoServiceRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<MonorepoService> findAll(UUID tenantId) {
        String sql = """
                SELECT repository, folder, service_name, spec_path FROM monorepo_services
                WHERE tenant_id = :tenantId AND deleted_at IS NULL
                ORDER BY position
                """;
        return jdbc.query(sql, new MapSqlParameterSource("tenantId", tenantId),
                (rs, _) -> new MonorepoService(rs.getString("repository"), rs.getString("folder"),
                        rs.getString("service_name"), rs.getString("spec_path")));
    }

    @Override
    public void replaceAll(UUID tenantId, List<MonorepoService> services) {
        jdbc.update("""
                UPDATE monorepo_services SET deleted_at = now()
                WHERE tenant_id = :tenantId AND deleted_at IS NULL
                """, new MapSqlParameterSource("tenantId", tenantId));
        String insert = """
                INSERT INTO monorepo_services (tenant_id, repository, folder, service_name, spec_path, position)
                VALUES (:tenantId, :repository, :folder, :serviceName, :specPath, :position)
                """;
        MapSqlParameterSource[] batch = new MapSqlParameterSource[services.size()];
        for (int i = 0; i < batch.length; i++) {
            MonorepoService s = services.get(i);
            batch[i] = new MapSqlParameterSource()
                    .addValue("tenantId", tenantId)
                    .addValue("repository", s.repository())
                    .addValue("folder", s.folder())
                    .addValue("serviceName", s.serviceName())
                    .addValue("specPath", s.specPath())
                    .addValue("position", i);
        }
        jdbc.batchUpdate(insert, batch);
    }
}

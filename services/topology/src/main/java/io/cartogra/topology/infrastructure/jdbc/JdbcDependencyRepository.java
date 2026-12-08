package io.cartogra.topology.infrastructure.jdbc;

import io.cartogra.topology.domain.Dependency;
import io.cartogra.topology.domain.DependencyProtocol;
import io.cartogra.topology.domain.DependencyType;
import io.cartogra.topology.repository.DependencyFilter;
import io.cartogra.topology.repository.DependencyRepository;
import io.cartogra.topology.repository.EdgePair;
import io.cartogra.topology.repository.EdgePairStat;
import io.cartogra.topology.repository.ObservedUpsert;
import io.cartogra.topology.repository.UpsertOutcome;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcDependencyRepository implements DependencyRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcDependencyRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Dependency> findById(UUID tenantId, UUID id) {
        String sql = """
                SELECT * FROM dependencies
                WHERE tenant_id = :tenantId AND id = :id AND deleted_at IS NULL
                """;
        var params = new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("id", id);
        return jdbc.query(sql, params, DEPENDENCY_MAPPER).stream().findFirst();
    }

    @Override
    public List<Dependency> findAll(UUID tenantId, DependencyFilter filter, int limit, int offset) {
        var sql = new StringBuilder("""
                SELECT * FROM dependencies
                WHERE tenant_id = :tenantId AND deleted_at IS NULL
                """);
        var params = new MapSqlParameterSource().addValue("tenantId", tenantId);
        applyFilter(sql, params, filter);
        sql.append(" ORDER BY created_at ASC LIMIT :limit OFFSET :offset");
        params.addValue("limit", limit).addValue("offset", offset);
        return jdbc.query(sql.toString(), params, DEPENDENCY_MAPPER);
    }

    @Override
    public long count(UUID tenantId, DependencyFilter filter) {
        var sql = new StringBuilder("""
                SELECT COUNT(*) FROM dependencies
                WHERE tenant_id = :tenantId AND deleted_at IS NULL
                """);
        var params = new MapSqlParameterSource().addValue("tenantId", tenantId);
        applyFilter(sql, params, filter);
        Long result = jdbc.queryForObject(sql.toString(), params, Long.class);
        return result != null ? result : 0L;
    }

    @Override
    public long countObserved(UUID tenantId) {
        String sql = """
                SELECT COUNT(*) FROM dependencies
                WHERE tenant_id = :tenantId AND dependency_type = 'observed' AND deleted_at IS NULL
                """;
        Long result = jdbc.queryForObject(sql, new MapSqlParameterSource().addValue("tenantId", tenantId), Long.class);
        return result != null ? result : 0L;
    }

    @Override
    public List<Dependency> findByService(UUID tenantId, UUID serviceId) {
        String sql = """
                SELECT * FROM dependencies
                WHERE tenant_id = :tenantId AND deleted_at IS NULL
                  AND (source_service_id = :serviceId OR target_service_id = :serviceId)
                """;
        var params = new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("serviceId", serviceId);
        return jdbc.query(sql, params, DEPENDENCY_MAPPER);
    }

    @Override
    public Dependency save(Dependency dependency) {
        String sql = """
                INSERT INTO dependencies (
                    id, tenant_id, source_service_id, target_service_id,
                    dependency_type, protocol, metadata, created_at, updated_at, deleted_at
                ) VALUES (
                    :id, :tenantId, :sourceServiceId, :targetServiceId,
                    :type, :protocol, :metadata, :createdAt, :updatedAt, :deletedAt
                )
                ON CONFLICT (id) DO UPDATE SET
                    source_service_id = EXCLUDED.source_service_id,
                    target_service_id = EXCLUDED.target_service_id,
                    dependency_type   = EXCLUDED.dependency_type,
                    protocol          = EXCLUDED.protocol,
                    metadata          = EXCLUDED.metadata,
                    updated_at        = EXCLUDED.updated_at,
                    deleted_at        = EXCLUDED.deleted_at
                RETURNING *
                """;
        return jdbc.queryForObject(sql, toParams(dependency), DEPENDENCY_MAPPER);
    }

    @Override
    public void softDelete(UUID tenantId, UUID id) {
        String sql = """
                UPDATE dependencies SET deleted_at = now(), updated_at = now()
                WHERE tenant_id = :tenantId AND id = :id AND deleted_at IS NULL
                """;
        jdbc.update(sql, new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("id", id));
    }

    @Override
    public List<Dependency> softDeleteAllForService(UUID tenantId, UUID serviceId) {
        String sql = """
                UPDATE dependencies SET deleted_at = now(), updated_at = now()
                WHERE tenant_id = :tenantId AND deleted_at IS NULL
                  AND (source_service_id = :serviceId OR target_service_id = :serviceId)
                RETURNING *
                """;
        return jdbc.query(sql, new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("serviceId", serviceId), DEPENDENCY_MAPPER);
    }

    @Override
    public Optional<Dependency> findByEdgeIdentity(UUID tenantId, UUID sourceServiceId, UUID targetServiceId,
            DependencyType type, DependencyProtocol protocol) {
        String sql = """
                SELECT * FROM dependencies
                WHERE tenant_id = :tenantId AND source_service_id = :sourceServiceId
                  AND target_service_id = :targetServiceId AND dependency_type = :type
                  AND protocol = :protocol AND deleted_at IS NULL
                """;
        var params = new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("sourceServiceId", sourceServiceId)
                .addValue("targetServiceId", targetServiceId)
                .addValue("type", type.toDbValue())
                .addValue("protocol", protocol.toDbValue());
        return jdbc.query(sql, params, DEPENDENCY_MAPPER).stream().findFirst();
    }

    @Override
    public ObservedUpsert upsertObserved(UUID tenantId, UUID sourceServiceId, UUID targetServiceId,
            DependencyProtocol protocol, Instant seenAt) {
        String sql = """
                INSERT INTO dependencies (tenant_id, source_service_id, target_service_id,
                                          dependency_type, protocol, last_seen_at)
                VALUES (:tenantId, :sourceServiceId, :targetServiceId, 'observed', :protocol, :seenAt)
                ON CONFLICT (tenant_id, source_service_id, target_service_id, dependency_type, protocol)
                    WHERE deleted_at IS NULL
                DO UPDATE SET last_seen_at = EXCLUDED.last_seen_at, updated_at = now()
                    WHERE dependencies.last_seen_at IS NULL
                       OR dependencies.last_seen_at < EXCLUDED.last_seen_at - interval '1 minute'
                RETURNING *, (xmax = 0) AS inserted
                """;
        var params = new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("sourceServiceId", sourceServiceId)
                .addValue("targetServiceId", targetServiceId)
                .addValue("protocol", protocol.toDbValue())
                .addValue("seenAt", Timestamp.from(seenAt));
        List<ObservedUpsert> rows = jdbc.query(sql, params, (rs, _) -> new ObservedUpsert(
                rs.getBoolean("inserted") ? UpsertOutcome.INSERTED : UpsertOutcome.REFRESHED, mapDependency(rs)));
        return rows.isEmpty() ? ObservedUpsert.unchanged() : rows.getFirst();
    }

    private void applyFilter(StringBuilder sql, MapSqlParameterSource params, DependencyFilter filter) {
        if (filter.serviceId() != null) {
            sql.append(" AND (source_service_id = :serviceId OR target_service_id = :serviceId)");
            params.addValue("serviceId", filter.serviceId());
        }
        if (filter.type() != null) {
            sql.append(" AND dependency_type = :type");
            params.addValue("type", filter.type().toDbValue());
        }
        if (filter.protocol() != null) {
            sql.append(" AND protocol = :protocol");
            params.addValue("protocol", filter.protocol().toDbValue());
        }
    }

    private MapSqlParameterSource toParams(Dependency d) {
        return new MapSqlParameterSource()
                .addValue("id", d.id())
                .addValue("tenantId", d.tenantId())
                .addValue("sourceServiceId", d.sourceServiceId())
                .addValue("targetServiceId", d.targetServiceId())
                .addValue("type", d.type().toDbValue())
                .addValue("protocol", d.protocol().toDbValue())
                .addValue("metadata", d.metadata())
                .addValue("createdAt", Timestamp.from(d.createdAt()))
                .addValue("updatedAt", Timestamp.from(d.updatedAt()))
                .addValue("deletedAt", d.deletedAt() != null ? Timestamp.from(d.deletedAt()) : null);
    }

    @Override
    public List<EdgePairStat> findLivePairs(UUID tenantId, DependencyType type) {
        String sql = """
                SELECT source_service_id, target_service_id,
                       MIN(created_at) AS first_created_at,
                       MAX(COALESCE(last_seen_at, created_at)) AS last_active_at
                FROM dependencies
                WHERE tenant_id = :tenantId AND dependency_type = :type AND deleted_at IS NULL
                GROUP BY source_service_id, target_service_id
                """;
        var params = new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("type", type.toDbValue());
        return jdbc.query(sql, params, (rs, _) -> new EdgePairStat(
                UUID.fromString(rs.getString("source_service_id")),
                UUID.fromString(rs.getString("target_service_id")),
                rs.getTimestamp("first_created_at").toInstant(),
                rs.getTimestamp("last_active_at").toInstant()));
    }

    @Override
    public boolean existsLive(UUID tenantId, DependencyType type) {
        String sql = """
                SELECT EXISTS (SELECT 1 FROM dependencies
                               WHERE tenant_id = :tenantId AND dependency_type = :type AND deleted_at IS NULL)
                """;
        var params = new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("type", type.toDbValue());
        return Boolean.TRUE.equals(jdbc.queryForObject(sql, params, Boolean.class));
    }

    @Override
    public List<DependencyProtocol> findLiveProtocols(UUID tenantId, UUID sourceServiceId, UUID targetServiceId,
            DependencyType type) {
        String sql = """
                SELECT DISTINCT protocol FROM dependencies
                WHERE tenant_id = :tenantId AND source_service_id = :sourceServiceId
                  AND target_service_id = :targetServiceId AND dependency_type = :type AND deleted_at IS NULL
                """;
        var params = new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("sourceServiceId", sourceServiceId)
                .addValue("targetServiceId", targetServiceId)
                .addValue("type", type.toDbValue());
        return jdbc.query(sql, params, (rs, _) -> DependencyProtocol.fromDbValue(rs.getString("protocol")));
    }

    @Override
    public List<Dependency> declareMissing(UUID tenantId, UUID sourceServiceId, UUID targetServiceId,
            List<DependencyProtocol> protocols, Instant now) {
        if (protocols.isEmpty()) {
            return List.of();
        }
        String sql = """
                INSERT INTO dependencies (id, tenant_id, source_service_id, target_service_id,
                                          dependency_type, protocol, created_at, updated_at)
                SELECT gen_random_uuid(), :tenantId, :sourceServiceId, :targetServiceId, 'declared', p, :now, :now
                FROM unnest(CAST(:protocols AS text[])) AS p
                WHERE NOT EXISTS (SELECT 1 FROM dependencies d
                                  WHERE d.tenant_id = :tenantId AND d.source_service_id = :sourceServiceId
                                    AND d.target_service_id = :targetServiceId AND d.dependency_type = 'declared'
                                    AND d.protocol = p AND d.deleted_at IS NULL)
                RETURNING *
                """;
        return jdbc.query(sql, new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("sourceServiceId", sourceServiceId)
                .addValue("targetServiceId", targetServiceId)
                .addValue("protocols", protocols.stream().map(DependencyProtocol::toDbValue).toArray(String[]::new))
                .addValue("now", Timestamp.from(now)), DEPENDENCY_MAPPER);
    }

    @Override
    public List<Dependency> softDeleteDeclaredPair(UUID tenantId, UUID sourceServiceId, UUID targetServiceId) {
        String sql = """
                UPDATE dependencies SET deleted_at = now(), updated_at = now()
                WHERE tenant_id = :tenantId AND source_service_id = :sourceServiceId
                  AND target_service_id = :targetServiceId AND dependency_type = 'declared'
                  AND deleted_at IS NULL
                RETURNING *
                """;
        return jdbc.query(sql, new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("sourceServiceId", sourceServiceId)
                .addValue("targetServiceId", targetServiceId), DEPENDENCY_MAPPER);
    }

    @Override
    public List<Dependency> softDeleteObservedPairs(UUID tenantId, Collection<EdgePair> pairs,
            DependencyProtocol protocol) {
        if (pairs.isEmpty()) {
            return List.of();
        }
        String sql = """
                UPDATE dependencies d SET deleted_at = now(), updated_at = now()
                FROM unnest(CAST(:sources AS uuid[]), CAST(:targets AS uuid[])) AS p(source_id, target_id)
                WHERE d.tenant_id = :tenantId AND d.source_service_id = p.source_id
                  AND d.target_service_id = p.target_id AND d.dependency_type = 'observed'
                  AND d.protocol = :protocol AND d.deleted_at IS NULL
                RETURNING d.*
                """;
        return jdbc.query(sql, new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("sources", pairs.stream().map(EdgePair::sourceServiceId).toArray(UUID[]::new))
                .addValue("targets", pairs.stream().map(EdgePair::targetServiceId).toArray(UUID[]::new))
                .addValue("protocol", protocol.toDbValue()), DEPENDENCY_MAPPER);
    }

    private static final RowMapper<Dependency> DEPENDENCY_MAPPER = (rs, _) -> mapDependency(rs);

    private static Dependency mapDependency(ResultSet rs) throws SQLException {
        return new Dependency(
                UUID.fromString(rs.getString("id")),
                UUID.fromString(rs.getString("tenant_id")),
                UUID.fromString(rs.getString("source_service_id")),
                UUID.fromString(rs.getString("target_service_id")),
                DependencyType.fromDbValue(rs.getString("dependency_type")),
                DependencyProtocol.fromDbValue(rs.getString("protocol")),
                rs.getString("metadata"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant(),
                rs.getTimestamp("deleted_at") != null ? rs.getTimestamp("deleted_at").toInstant() : null);
    }
}

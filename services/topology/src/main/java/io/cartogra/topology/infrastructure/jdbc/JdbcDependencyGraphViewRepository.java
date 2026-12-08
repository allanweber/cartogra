package io.cartogra.topology.infrastructure.jdbc;

import io.cartogra.topology.domain.BlastRadiusDirection;
import io.cartogra.topology.domain.DependencyProtocol;
import io.cartogra.topology.domain.DependencyType;
import io.cartogra.topology.domain.GraphEdge;
import io.cartogra.topology.repository.BlastRadiusRow;
import io.cartogra.topology.repository.DependencyGraphViewRepository;
import io.cartogra.topology.repository.FanInRow;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public class JdbcDependencyGraphViewRepository implements DependencyGraphViewRepository {

    private static final int TRAVERSAL_TIMEOUT_SECONDS = 10;

    private static final List<String> FAILURE_PROTOCOLS = Arrays.stream(DependencyProtocol.values())
            .filter(DependencyProtocol::propagatesFailure)
            .map(DependencyProtocol::toDbValue)
            .toList();

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;
    private final NamedParameterJdbcTemplate traversalJdbc;

    public JdbcDependencyGraphViewRepository(JdbcTemplate jdbc, NamedParameterJdbcTemplate namedJdbc) {
        this.jdbc = jdbc;
        this.namedJdbc = namedJdbc;
        JdbcTemplate bounded = new JdbcTemplate(jdbc.getDataSource());
        bounded.setQueryTimeout(TRAVERSAL_TIMEOUT_SECONDS);
        this.traversalJdbc = new NamedParameterJdbcTemplate(bounded);
    }

    @Override
    public void refresh() {
        jdbc.execute("SELECT refresh_dependency_graph_edges()");
    }

    @Override
    public List<GraphEdge> findByServiceIds(UUID tenantId, Collection<UUID> serviceIds, @Nullable DependencyType type) {
        if (serviceIds.isEmpty()) {
            return List.of();
        }
        var sql = new StringBuilder("""
                SELECT * FROM dependency_graph_edges
                WHERE tenant_id = :tenantId
                  AND (source_service_id IN (:serviceIds) OR target_service_id IN (:serviceIds))
                """);
        var params = new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("serviceIds", serviceIds);
        if (type != null) {
            sql.append(" AND dependency_type = :type");
            params.addValue("type", type.toDbValue());
        }
        return namedJdbc.query(sql.toString(), params, GRAPH_EDGE_MAPPER);
    }

    private static final RowMapper<GraphEdge> GRAPH_EDGE_MAPPER = (rs, _) -> mapGraphEdge(rs);

    private static GraphEdge mapGraphEdge(ResultSet rs) throws SQLException {
        return new GraphEdge(
                UUID.fromString(rs.getString("tenant_id")),
                UUID.fromString(rs.getString("source_service_id")),
                UUID.fromString(rs.getString("target_service_id")),
                DependencyType.fromDbValue(rs.getString("dependency_type")),
                DependencyProtocol.fromDbValue(rs.getString("protocol")),
                rs.getString("metadata"));
    }

    /** UPSTREAM = "what serviceId depends on" — forward traversal, source -&gt; target. */
    private static final String UPSTREAM_BLAST_RADIUS_SQL = """
            WITH RECURSIVE traversal AS (
                SELECT :serviceId::uuid AS service_id, 0 AS depth, ARRAY[:serviceId::uuid] AS visited
                UNION ALL
                SELECT e.target_service_id, t.depth + 1, t.visited || e.target_service_id
                FROM dependency_graph_edges e
                JOIN traversal t ON t.service_id = e.source_service_id
                WHERE e.tenant_id = :tenantId
                  AND e.protocol IN (:failureProtocols)
                  AND t.depth < :maxDepthPlusOne
                  AND NOT (e.target_service_id = ANY(t.visited))
            )
            SELECT service_id, MIN(depth) AS depth
            FROM traversal
            WHERE depth > 0
            GROUP BY service_id
            ORDER BY depth, service_id
            """;

    /** DOWNSTREAM = "who is impacted if serviceId fails" — backward traversal, target -&gt; source. */
    private static final String DOWNSTREAM_BLAST_RADIUS_SQL = """
            WITH RECURSIVE traversal AS (
                SELECT :serviceId::uuid AS service_id, 0 AS depth, ARRAY[:serviceId::uuid] AS visited
                UNION ALL
                SELECT e.source_service_id, t.depth + 1, t.visited || e.source_service_id
                FROM dependency_graph_edges e
                JOIN traversal t ON t.service_id = e.target_service_id
                WHERE e.tenant_id = :tenantId
                  AND e.protocol IN (:failureProtocols)
                  AND t.depth < :maxDepthPlusOne
                  AND NOT (e.source_service_id = ANY(t.visited))
            )
            SELECT service_id, MIN(depth) AS depth
            FROM traversal
            WHERE depth > 0
            GROUP BY service_id
            ORDER BY depth, service_id
            """;

    private static final RowMapper<BlastRadiusRow> BLAST_RADIUS_ROW_MAPPER =
            (rs, _) -> new BlastRadiusRow(UUID.fromString(rs.getString("service_id")), rs.getInt("depth"));

    @Override
    public List<BlastRadiusRow> findBlastRadius(UUID tenantId, UUID serviceId, BlastRadiusDirection direction, int maxDepth) {
        String sql = direction == BlastRadiusDirection.UPSTREAM ? UPSTREAM_BLAST_RADIUS_SQL : DOWNSTREAM_BLAST_RADIUS_SQL;
        var params = new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("serviceId", serviceId)
                .addValue("maxDepthPlusOne", maxDepth + 1)
                .addValue("failureProtocols", FAILURE_PROTOCOLS);
        return traversalJdbc.query(sql, params, BLAST_RADIUS_ROW_MAPPER);
    }

    /**
     * Closed directed walks that revisit no node before returning to their start. A {@code
     * visited} array (same idiom as the blast-radius traversals above) both prunes non-elementary
     * walks and, once flattened, becomes the response's member list. The base case starts from
     * every edge rather than every node, since a cycle needs at least one edge and self-edges are
     * already rejected at write time — so the shortest possible cycle is a 2-node mutual
     * dependency, closing at depth 2. The walk runs over distinct (source, target) pairs, not raw view
     * rows, so parallel edges (same pair, different type or protocol) don't multiply the fan-out per
     * hop. Every walk is anchored at the smallest id in its cycle (all
     * other members must compare greater than {@code start_id}), so each cycle is found exactly once
     * instead of once per member, and {@code ORDER BY} makes the row cap cut off the same cycles on
     * every call.
     */
    private static final String CYCLES_SQL = """
            WITH RECURSIVE pairs AS (
                SELECT DISTINCT source_service_id, target_service_id
                FROM dependency_graph_edges
                WHERE tenant_id = :tenantId
                  AND protocol IN (:failureProtocols)
                  %s
            ), walk AS (
                SELECT source_service_id AS start_id, target_service_id AS current_id,
                       ARRAY[source_service_id, target_service_id] AS visited, 1 AS depth
                FROM pairs
                WHERE source_service_id < target_service_id
                UNION ALL
                SELECT w.start_id, e.target_service_id, w.visited || e.target_service_id, w.depth + 1
                FROM walk w
                JOIN pairs e ON e.source_service_id = w.current_id
                WHERE w.current_id <> w.start_id
                  AND w.depth < :maxLength
                  AND (e.target_service_id = w.start_id
                       OR (e.target_service_id > w.start_id AND e.target_service_id <> ALL(w.visited)))
            )
            SELECT DISTINCT visited FROM walk WHERE current_id = start_id ORDER BY visited LIMIT :maxRows
            """;

    @Override
    public List<List<UUID>> findCycles(UUID tenantId, @Nullable DependencyType type, int maxLength, int maxRows) {
        String baseFilter = type != null ? "AND dependency_type = :type" : "";
        String sql = CYCLES_SQL.formatted(baseFilter);
        var params = new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("maxLength", maxLength)
                .addValue("maxRows", maxRows)
                .addValue("failureProtocols", FAILURE_PROTOCOLS);
        if (type != null) {
            params.addValue("type", type.toDbValue());
        }
        return traversalJdbc.query(sql, params, CYCLE_PATH_MAPPER);
    }

    private static final RowMapper<List<UUID>> CYCLE_PATH_MAPPER = (rs, _) -> mapCyclePath(rs);

    private static List<UUID> mapCyclePath(ResultSet rs) throws SQLException {
        UUID[] visited = (UUID[]) rs.getArray("visited").getArray();
        return List.of(visited);
    }

    private static final String FAN_IN_SQL = """
            SELECT target_service_id AS service_id, COUNT(DISTINCT source_service_id) AS fan_in
            FROM dependency_graph_edges
            WHERE tenant_id = :tenantId
              AND protocol IN (:failureProtocols)
            GROUP BY target_service_id
            HAVING COUNT(DISTINCT source_service_id) >= :minFanIn
            ORDER BY fan_in DESC, target_service_id
            LIMIT :maxRows
            """;

    private static final RowMapper<FanInRow> FAN_IN_ROW_MAPPER =
            (rs, _) -> new FanInRow(UUID.fromString(rs.getString("service_id")), rs.getInt("fan_in"));

    @Override
    public List<FanInRow> findFanIn(UUID tenantId, int minFanIn, int maxRows) {
        var params = new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("minFanIn", minFanIn)
                .addValue("maxRows", maxRows)
                .addValue("failureProtocols", FAILURE_PROTOCOLS);
        return namedJdbc.query(FAN_IN_SQL, params, FAN_IN_ROW_MAPPER);
    }
}

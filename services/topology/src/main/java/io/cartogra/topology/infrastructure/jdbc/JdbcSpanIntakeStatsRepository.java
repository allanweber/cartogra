package io.cartogra.topology.infrastructure.jdbc;

import io.cartogra.topology.repository.SpanIntakeStatsRepository;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcSpanIntakeStatsRepository implements SpanIntakeStatsRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcSpanIntakeStatsRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void touch(UUID tenantId, Instant now) {
        String sql = """
                INSERT INTO span_intake_stats (tenant_id, last_span_at, updated_at)
                VALUES (:tenantId, :now, :now)
                ON CONFLICT (tenant_id) DO UPDATE
                SET last_span_at = excluded.last_span_at, updated_at = excluded.updated_at
                WHERE span_intake_stats.last_span_at < excluded.last_span_at - interval '1 minute'
                """;
        jdbc.update(sql, new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("now", Timestamp.from(now)));
    }

    @Override
    public Optional<Instant> find(UUID tenantId) {
        String sql = "SELECT last_span_at FROM span_intake_stats WHERE tenant_id = :tenantId";
        return jdbc.query(sql, new MapSqlParameterSource().addValue("tenantId", tenantId),
                (rs, _) -> rs.getTimestamp("last_span_at").toInstant()).stream().findFirst();
    }
}

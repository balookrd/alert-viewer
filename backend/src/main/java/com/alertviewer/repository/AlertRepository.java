package com.alertviewer.repository;

import com.alertviewer.config.InstanceColumnResolver;
import com.alertviewer.domain.AlertRecord;
import com.alertviewer.domain.AlertState;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

@Repository
@ConditionalOnProperty(name = "app.storage.mode", havingValue = "postgres", matchIfMissing = true)
public class AlertRepository implements AlertStorage {

    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};
    private static final TypeReference<Map<String, String>> STRING_MAP_TYPE = new TypeReference<>() {};

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final RowMapper<AlertRecord> rowMapper;

    public AlertRepository(NamedParameterJdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.rowMapper = (rs, rowNum) -> new AlertRecord(
                rs.getLong("id"),
                rs.getString("source_id"),
                rs.getString("fingerprint"),
                rs.getString("alert_name"),
                rs.getString("severity"),
                rs.getString("env"),
                rs.getString("alert_group"),
                AlertState.valueOf(rs.getString("state")),
                fromJsonList(rs.getString("silenced_by")),
                fromJsonList(rs.getString("inhibited_by")),
                fromJsonMap(rs.getString("labels")),
                fromJsonMap(rs.getString("annotations")),
                rs.getString("generator_url"),
                toInstant(rs.getTimestamp("starts_at")),
                toInstant(rs.getTimestamp("ends_at")),
                toInstant(rs.getTimestamp("source_updated_at")),
                toInstant(rs.getTimestamp("last_seen_at")),
                toInstant(rs.getTimestamp("resolved_at"))
        );
    }

    public void upsertBatch(List<AlertRecord> alerts) {
        if (alerts.isEmpty()) {
            return;
        }
        Map<String, AlertRecord> deduped = new LinkedHashMap<>(alerts.size());
        for (AlertRecord alert : alerts) {
            deduped.putIfAbsent(alert.sourceId() + "|" + alert.fingerprint(), alert);
        }

        Set<String> sourceIds = new HashSet<>();
        for (AlertRecord alert : deduped.values()) {
            sourceIds.add(alert.sourceId());
        }

        Map<String, Long> openIdsByKey = new HashMap<>();
        jdbc.query(
                "SELECT id, source_id, fingerprint FROM alerts WHERE source_id IN (:sourceIds) AND state IN ('ACTIVE', 'SUPPRESSED')",
                Map.of("sourceIds", sourceIds),
                rs -> {
                    openIdsByKey.put(rs.getString("source_id") + "|" + rs.getString("fingerprint"), rs.getLong("id"));
                }
        );

        List<MapSqlParameterSource> updateParams = new java.util.ArrayList<>();
        List<AlertRecord> toInsert = new java.util.ArrayList<>();

        for (AlertRecord alert : deduped.values()) {
            Long openId = openIdsByKey.get(alert.sourceId() + "|" + alert.fingerprint());
            if (openId != null) {
                updateParams.add(alertParams(alert).addValue("id", openId));
            } else {
                toInsert.add(alert);
            }
        }

        if (!updateParams.isEmpty()) {
            String updateSql = """
                    UPDATE alerts SET
                        alert_name = :alertName,
                        severity = :severity,
                        env = :env,
                        alert_group = :alertGroup,
                        state = :state,
                        silenced_by = CAST(:silencedBy AS jsonb),
                        inhibited_by = CAST(:inhibitedBy AS jsonb),
                        labels = CAST(:labels AS jsonb),
                        annotations = CAST(:annotations AS jsonb),
                        generator_url = :generatorUrl,
                        ends_at = :endsAt,
                        source_updated_at = :sourceUpdatedAt,
                        last_seen_at = :lastSeenAt,
                        resolved_at = NULL
                    WHERE id = :id
                    """;
            jdbc.batchUpdate(updateSql, updateParams.toArray(MapSqlParameterSource[]::new));
        }

        if (!toInsert.isEmpty()) {
            String insertSql = """
                    INSERT INTO alerts (
                        source_id, fingerprint, alert_name, severity, env, alert_group,
                        state, silenced_by, inhibited_by, labels, annotations, generator_url,
                        starts_at, ends_at, source_updated_at, last_seen_at, resolved_at
                    ) VALUES (
                        :sourceId, :fingerprint, :alertName, :severity, :env, :alertGroup,
                        :state, CAST(:silencedBy AS jsonb), CAST(:inhibitedBy AS jsonb),
                        CAST(:labels AS jsonb), CAST(:annotations AS jsonb), :generatorUrl,
                        :startsAt, :endsAt, :sourceUpdatedAt, :lastSeenAt, NULL
                    )
                    ON CONFLICT (source_id, fingerprint, starts_at) DO UPDATE SET
                        alert_name = EXCLUDED.alert_name,
                        severity = EXCLUDED.severity,
                        env = EXCLUDED.env,
                        alert_group = EXCLUDED.alert_group,
                        state = EXCLUDED.state,
                        silenced_by = EXCLUDED.silenced_by,
                        inhibited_by = EXCLUDED.inhibited_by,
                        labels = EXCLUDED.labels,
                        annotations = EXCLUDED.annotations,
                        generator_url = EXCLUDED.generator_url,
                        ends_at = EXCLUDED.ends_at,
                        source_updated_at = EXCLUDED.source_updated_at,
                        last_seen_at = EXCLUDED.last_seen_at,
                        resolved_at = NULL
                    """;
            MapSqlParameterSource[] batch = toInsert.stream()
                    .map(this::alertParams)
                    .toArray(MapSqlParameterSource[]::new);
            jdbc.batchUpdate(insertSql, batch);
        }
    }

    private MapSqlParameterSource alertParams(AlertRecord alert) {
        return new MapSqlParameterSource()
                .addValue("sourceId", alert.sourceId())
                .addValue("fingerprint", alert.fingerprint())
                .addValue("alertName", alert.alertName())
                .addValue("severity", alert.severity())
                .addValue("env", alert.env())
                .addValue("alertGroup", alert.alertGroup())
                .addValue("state", alert.state().name())
                .addValue("silencedBy", toJson(alert.silencedBy()))
                .addValue("inhibitedBy", toJson(alert.inhibitedBy()))
                .addValue("labels", toJson(alert.labels()))
                .addValue("annotations", toJson(alert.annotations()))
                .addValue("generatorUrl", alert.generatorUrl())
                .addValue("startsAt", toTimestamp(alert.startsAt()))
                .addValue("endsAt", toTimestamp(alert.endsAt()))
                .addValue("sourceUpdatedAt", toTimestamp(alert.sourceUpdatedAt()))
                .addValue("lastSeenAt", toTimestamp(alert.lastSeenAt()));
    }

    public int resolveMissing(String sourceId, List<AlertRecord> currentSnapshot, Instant syncTime) {
        Set<String> presentFingerprints = new HashSet<>(currentSnapshot.size());
        for (AlertRecord alert : currentSnapshot) {
            presentFingerprints.add(alert.fingerprint());
        }

        String selectOpenSql = """
                SELECT id, fingerprint
                FROM alerts
                WHERE source_id = :sourceId AND state IN ('ACTIVE', 'SUPPRESSED')
                """;

        List<Long> missingIds = jdbc.query(selectOpenSql, Map.of("sourceId", sourceId), (rs, rowNum) -> {
            String fp = rs.getString("fingerprint");
            return presentFingerprints.contains(fp) ? null : rs.getLong("id");
        }).stream().filter(java.util.Objects::nonNull).toList();

        if (missingIds.isEmpty()) {
            return 0;
        }

        String resolveSql = """
                UPDATE alerts
                SET state = 'RESOLVED', resolved_at = :resolvedAt
                WHERE id IN (:ids)
                """;
        return jdbc.update(resolveSql, new MapSqlParameterSource()
                .addValue("resolvedAt", toTimestamp(syncTime))
                .addValue("ids", missingIds));
    }

    public ActiveAlertsResult findActive(AlertFilter filter) {
        AlertFilter effectiveFilter = filter.states().isEmpty()
                ? new AlertFilter(
                        filter.sourceId(),
                        List.of(AlertState.ACTIVE, AlertState.SUPPRESSED),
                        filter.severities(),
                        filter.env(),
                        filter.query(),
                        filter.labels(),
                        filter.from(),
                        filter.to(),
                        filter.sort()
                )
                : filter;

        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = buildWhereClause(effectiveFilter, params);
        String orderBy = resolveActiveOrderBy(effectiveFilter.sort());

        String sql = "SELECT * FROM alerts " + where + " ORDER BY " + orderBy;
        List<AlertRecord> items = jdbc.query(sql, params, rowMapper);

        Map<String, Long> countsBySeverity = new LinkedHashMap<>();
        Map<String, Long> countsByState = new LinkedHashMap<>();

        String aggSql = """
                SELECT state, severity, COUNT(*) AS cnt
                FROM alerts
                WHERE state IN ('ACTIVE', 'SUPPRESSED')
                GROUP BY state, severity
                """;
        jdbc.query(aggSql, Map.of(), rs -> {
            String state = rs.getString("state");
            String severity = rs.getString("severity");
            long count = rs.getLong("cnt");
            countsByState.merge(state, count, Long::sum);
            countsBySeverity.merge(severity, count, Long::sum);
        });

        long totalOpen = countsByState.values().stream().mapToLong(Long::longValue).sum();
        return new ActiveAlertsResult(items, countsBySeverity, countsByState, totalOpen);
    }

    public AlertPage findArchive(AlertFilter filter, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 200);

        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = buildWhereClause(filter, params);

        String countSql = "SELECT COUNT(*) FROM alerts " + where;
        Long total = jdbc.queryForObject(countSql, params, Long.class);
        long totalElements = total == null ? 0L : total;

        params.addValue("limit", safeSize);
        params.addValue("offset", safePage * safeSize);

        String dataSql = "SELECT * FROM alerts " + where + " ORDER BY starts_at DESC, id DESC LIMIT :limit OFFSET :offset";
        List<AlertRecord> items = jdbc.query(dataSql, params, rowMapper);
        int totalPages = (int) Math.ceil((double) totalElements / safeSize);

        return new AlertPage(items, safePage, safeSize, totalElements, totalPages);
    }

    public Optional<AlertRecord> findById(long id) {
        List<AlertRecord> rows = jdbc.query("SELECT * FROM alerts WHERE id = :id", Map.of("id", id), rowMapper);
        return rows.stream().findFirst();
    }

    public List<String> findDistinctEnvs() {
        return jdbc.queryForList(
                "SELECT DISTINCT env FROM alerts WHERE env IS NOT NULL ORDER BY env",
                Map.of(),
                String.class
        );
    }

    public long countAll() {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM alerts", Map.of(), Long.class);
        return count == null ? 0L : count;
    }

    @Override
    @Transactional
    public SyncOutcome reconcileSnapshot(String sourceId, List<AlertRecord> snapshot, Instant syncTime) {
        upsertBatch(snapshot);
        int resolved = resolveMissing(sourceId, snapshot, syncTime);
        return new SyncOutcome(snapshot.size(), resolved);
    }

    @Override
    public ActiveAlertsResult queryActive(AlertFilter filter) {
        return findActive(filter);
    }

    @Override
    public AlertPage queryArchive(AlertFilter filter, int page, int size) {
        return findArchive(filter, page, size);
    }

    @Override
    public Optional<AlertRecord> loadById(long id) {
        return findById(id);
    }

    @Override
    public List<String> listEnvironments() {
        return findDistinctEnvs();
    }

    @Transactional
    public int recomputeEnvironments(InstanceColumnResolver resolver) {
        if (resolver == null) {
            return 0;
        }
        final int batchSize = 500;
        List<MapSqlParameterSource> batch = new ArrayList<>(batchSize);
        int[] updated = {0};

        jdbc.query(
                "SELECT id, source_id, alert_name, severity, env, alert_group, labels, annotations FROM alerts",
                Map.of(),
                rs -> {
                    long id = rs.getLong("id");
                    String sourceId = rs.getString("source_id");
                    String alertName = rs.getString("alert_name");
                    String severity = rs.getString("severity");
                    String currentEnv = rs.getString("env");
                    String alertGroup = rs.getString("alert_group");
                    Map<String, String> labels = fromJsonMap(rs.getString("labels"));
                    Map<String, String> annotations = fromJsonMap(rs.getString("annotations"));

                    String resolvedEnv = resolver.resolveSecondary(
                            sourceId, labels, annotations, alertName, severity, alertGroup
                    );
                    if (!Objects.equals(currentEnv, resolvedEnv)) {
                        MapSqlParameterSource params = new MapSqlParameterSource()
                                .addValue("id", id)
                                .addValue("env", resolvedEnv, Types.VARCHAR);
                        batch.add(params);
                        if (batch.size() >= batchSize) {
                            flushEnvBatch(batch);
                            updated[0] += batch.size();
                            batch.clear();
                        }
                    }
                }
        );

        if (!batch.isEmpty()) {
            flushEnvBatch(batch);
            updated[0] += batch.size();
        }
        return updated[0];
    }

    private void flushEnvBatch(List<MapSqlParameterSource> batch) {
        jdbc.batchUpdate(
                "UPDATE alerts SET env = :env WHERE id = :id",
                batch.toArray(MapSqlParameterSource[]::new)
        );
    }

    @Override
    public long totalAlertCount() {
        return countAll();
    }

    @Override
    public long countArchived() {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM alerts WHERE state = 'RESOLVED'", Map.of(), Long.class);
        return count == null ? 0L : count;
    }

    @Override
    public int purgeResolvedBefore(Instant cutoff) {
        return deleteResolvedOlderThan(cutoff);
    }

    public int deleteResolvedOlderThan(Instant cutoff) {
        String sql = """
                DELETE FROM alerts
                WHERE state = 'RESOLVED'
                  AND COALESCE(resolved_at, starts_at) < :cutoff
                """;
        return jdbc.update(sql, Map.of("cutoff", toTimestamp(cutoff)));
    }

    private String buildWhereClause(AlertFilter filter, MapSqlParameterSource params) {
        StringBuilder where = new StringBuilder("WHERE 1=1");

        if (filter.sourceId() != null && !filter.sourceId().isBlank()) {
            where.append(" AND source_id = :sourceId");
            params.addValue("sourceId", filter.sourceId().trim());
        }
        if (!filter.states().isEmpty()) {
            where.append(" AND state IN (:states)");
            params.addValue("states", filter.states().stream().map(Enum::name).toList());
        }
        if (!filter.severities().isEmpty()) {
            where.append(" AND severity IN (:severities)");
            params.addValue("severities", filter.severities().stream().map(s -> s.toLowerCase(java.util.Locale.ROOT)).toList());
        }
        if (filter.env() != null && !filter.env().isBlank()) {
            where.append(" AND env = :env");
            params.addValue("env", filter.env().trim());
        }
        if (filter.from() != null) {
            where.append(" AND COALESCE(resolved_at, last_seen_at, starts_at) >= :from");
            params.addValue("from", toTimestamp(filter.from()));
        }
        if (filter.to() != null) {
            where.append(" AND starts_at <= :to");
            params.addValue("to", toTimestamp(filter.to()));
        }
        List<SearchQueryParser.SearchToken> searchTokens = SearchQueryParser.parse(filter.query());
        for (int i = 0; i < searchTokens.size(); i++) {
            SearchQueryParser.SearchToken token = searchTokens.get(i);
            String paramName = "queryToken" + i;
            where.append(" AND (");
            if (token.scope() == SearchQueryParser.Scope.HOST) {
                appendHostLikeConditions(where, paramName);
            } else {
                where.append("alert_name ILIKE :").append(paramName).append(" ESCAPE '\\'")
                        .append(" OR COALESCE(env, '') ILIKE :").append(paramName).append(" ESCAPE '\\'")
                        .append(" OR COALESCE(annotations->>'summary', '') ILIKE :").append(paramName).append(" ESCAPE '\\'")
                        .append(" OR ");
                appendHostLikeConditions(where, paramName);
            }
            where.append(")");
            params.addValue(paramName, "%" + escapeLike(token.value()) + "%");
        }
        int idx = 0;
        for (var entry : filter.labels().entrySet()) {
            String paramName = "labelFilter" + idx++;
            where.append(" AND labels @> CAST(:").append(paramName).append(" AS jsonb)");
            params.addValue(paramName, toJson(Map.of(entry.getKey(), entry.getValue())));
        }

        return where.toString();
    }

    private static void appendHostLikeConditions(StringBuilder where, String paramName) {
        List<String> keys = SearchQueryParser.HOST_LABEL_KEYS;
        for (int i = 0; i < keys.size(); i++) {
            if (i > 0) {
                where.append(" OR ");
            }
            where.append("COALESCE(labels->>'").append(keys.get(i)).append("', '') ILIKE :")
                    .append(paramName).append(" ESCAPE '\\'");
        }
    }

    private static String escapeLike(String token) {
        return token
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    private static String resolveActiveOrderBy(String sort) {
        if ("starts_at_desc".equalsIgnoreCase(sort)) {
            return "starts_at DESC, id DESC";
        }
        if ("starts_at_asc".equalsIgnoreCase(sort)) {
            return "starts_at ASC, id ASC";
        }
        return "CASE severity WHEN 'critical' THEN 1 WHEN 'warning' THEN 2 WHEN 'info' THEN 3 ELSE 4 END ASC, starts_at DESC, id DESC";
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize JSON", e);
        }
    }

    private List<String> fromJsonList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, STRING_LIST_TYPE);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize JSON list", e);
        }
    }

    private Map<String, String> fromJsonMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, STRING_MAP_TYPE);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize JSON map", e);
        }
    }

    private static Timestamp toTimestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}

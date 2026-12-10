package com.alertviewer.repository;

import com.alertviewer.domain.AlertRecord;
import com.alertviewer.domain.AlertState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "app.poller.initial-sync-on-startup=false",
        "app.poller.interval=PT1H"
})
@Testcontainers
class AlertRepositoryIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    AlertRepository repository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanTable() {
        jdbcTemplate.execute("TRUNCATE TABLE alerts RESTART IDENTITY");
    }

    @Test
    void upsertsIdempotentlyAndResolvesMissingWithinSameSourceOnly() {
        Instant t1 = Instant.parse("2026-12-10T10:00:00Z");
        Instant t2 = Instant.parse("2026-12-10T10:05:00Z");

        var a1 = alert("src-1", "fp-1", "NodeDown", "critical", "prod", AlertState.ACTIVE, t1, t1);
        var a2 = alert("src-1", "fp-2", "DiskHigh", "warning", "prod", AlertState.SUPPRESSED, t1, t1);
        var b1 = alert("src-2", "fp-3", "OtherAlert", "info", "stage", AlertState.ACTIVE, t1, t1);

        repository.upsertBatch(List.of(a1, a2, b1));

        // Повторный upsert a1 + исчезновение a2 из снимка src-1
        var a1Updated = alert("src-1", "fp-1", "NodeDown", "critical", "prod", AlertState.ACTIVE, t1, t2);
        repository.upsertBatch(List.of(a1Updated));
        int resolved = repository.resolveMissing("src-1", List.of(a1Updated), t2);

        assertThat(resolved).isEqualTo(1);
        assertThat(repository.countAll()).isEqualTo(3);

        var active = repository.findActive(new AlertFilter(null, null, null, null, null, null, null, null, null));
        assertThat(active.items()).hasSize(2);
        assertThat(active.countsByState()).containsEntry("ACTIVE", 2L);
        assertThat(active.countsBySeverity()).containsEntry("critical", 1L).containsEntry("info", 1L);

        var archive = repository.findArchive(
                new AlertFilter("src-1", List.of(AlertState.RESOLVED), null, null, "DiskHigh", Map.of("env", "prod"), null, null, null),
                0, 20
        );
        assertThat(archive.totalElements()).isEqualTo(1);
        assertThat(archive.items().getFirst().fingerprint()).isEqualTo("fp-2");
        assertThat(archive.items().getFirst().resolvedAt()).isEqualTo(t2);
    }

    @Test
    void deletesOnlyOldResolvedAlertsOnRetention() {
        Instant oldTime = Instant.parse("2026-01-01T00:00:00Z");
        Instant recentTime = Instant.parse("2026-12-10T00:00:00Z");

        var oldOpen = alert("src-1", "fp-old", "Old", "warning", "prod", AlertState.ACTIVE, oldTime, oldTime);
        var recentOpen = alert("src-1", "fp-new", "New", "warning", "prod", AlertState.ACTIVE, recentTime, recentTime);
        repository.upsertBatch(List.of(oldOpen, recentOpen));
        repository.resolveMissing("src-1", List.of(recentOpen), oldTime.plusSeconds(60));

        int deleted = repository.deleteResolvedOlderThan(Instant.parse("2026-06-01T00:00:00Z"));
        assertThat(deleted).isEqualTo(1);
        assertThat(repository.countAll()).isEqualTo(1);
    }

    private static AlertRecord alert(
            String sourceId, String fp, String name, String severity, String env,
            AlertState state, Instant startsAt, Instant lastSeenAt
    ) {
        return new AlertRecord(
                null,
                sourceId,
                fp,
                name,
                severity,
                env,
                "group-1",
                state,
                state == AlertState.SUPPRESSED ? List.of("silence-1") : List.of(),
                List.of(),
                Map.of("alertname", name, "env", env, "instance", "host-1:9100"),
                Map.of("summary", name + " summary"),
                "http://vmalert/1",
                startsAt,
                startsAt.plusSeconds(300),
                lastSeenAt,
                lastSeenAt,
                null
        );
    }
}

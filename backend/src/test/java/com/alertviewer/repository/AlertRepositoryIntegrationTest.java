package com.alertviewer.repository;

import com.alertviewer.config.AppProperties;
import com.alertviewer.config.InstanceColumnResolver;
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

import java.time.Duration;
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
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:19-alpine");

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

    @Test
    void deduplicatesOpenAlertsByFingerprintAcrossHaReplicasWithDifferentStartsAt() {
        Instant starts1 = Instant.parse("2026-12-02T16:15:00Z");
        Instant starts2 = Instant.parse("2026-12-02T16:00:00Z");
        Instant starts3 = Instant.parse("2026-12-02T15:44:00Z");
        Instant sync1 = Instant.parse("2026-12-11T02:00:00Z");
        Instant sync2 = Instant.parse("2026-12-11T02:00:30Z");
        Instant sync3 = Instant.parse("2026-12-11T02:01:00Z");

        var r1 = alert("src-ha", "fp-ha", "DeadMansSwitch", "none", "k3s", AlertState.ACTIVE, starts1, sync1);
        var out1 = repository.reconcileSnapshot("src-ha", List.of(r1), sync1);
        assertThat(out1.resolvedCount()).isZero();

        var r2 = alert("src-ha", "fp-ha", "DeadMansSwitch", "none", "k3s", AlertState.ACTIVE, starts2, sync2);
        var out2 = repository.reconcileSnapshot("src-ha", List.of(r2), sync2);
        assertThat(out2.resolvedCount()).isZero();

        var r3 = alert("src-ha", "fp-ha", "DeadMansSwitch", "none", "k3s", AlertState.ACTIVE, starts3, sync3);
        var out3 = repository.reconcileSnapshot("src-ha", List.of(r3), sync3);
        assertThat(out3.resolvedCount()).isZero();

        assertThat(repository.countAll()).isEqualTo(1);
        assertThat(repository.findArchive(
                new AlertFilter("src-ha", List.of(AlertState.RESOLVED), null, null, null, null, null, null, null),
                0, 10
        ).totalElements()).isZero();
        var active = repository.queryActive(new AlertFilter("src-ha", null, null, null, null, null, null, null, null));
        assertThat(active.items()).hasSize(1);
        assertThat(active.items().getFirst().startsAt()).isEqualTo(starts1);
    }

    @Test
    void filtersArchiveFromByResolutionTimeForLongLivedAlerts() {
        Instant startedLongAgo = Instant.parse("2026-12-02T15:00:00Z");
        Instant sync1 = Instant.parse("2026-12-11T01:00:00Z");
        Instant resolvedToday = Instant.parse("2026-12-11T02:00:00Z");

        var oldAlert = alert("src-1", "fp-long", "LongAlert", "warning", "prod", AlertState.ACTIVE, startedLongAgo, sync1);
        repository.reconcileSnapshot("src-1", List.of(oldAlert), sync1);
        repository.reconcileSnapshot("src-1", List.of(), resolvedToday);

        var archive = repository.findArchive(
                new AlertFilter(null, List.of(AlertState.RESOLVED), null, null, null, null,
                        Instant.parse("2026-12-10T03:00:00Z"), null, null),
                0, 20
        );
        assertThat(archive.totalElements()).isEqualTo(1);
        assertThat(archive.items().getFirst().fingerprint()).isEqualTo("fp-long");
    }

    @Test
    void searchesBySubstringsAcrossAlertNameHostAnnotationsAndMultipleTokens() {
        Instant t1 = Instant.parse("2026-12-10T10:00:00Z");
        Instant t2 = Instant.parse("2026-12-10T10:05:00Z");

        var cpuAlert = new AlertRecord(
                null, "janus", "fp-cpu", "HighCpuUsage", "critical", "prod_backend", "janus-core",
                AlertState.ACTIVE, List.of(), List.of(),
                Map.of(
                        "alertname", "HighCpuUsage",
                        "instance", "node-01.prod.internal:9100",
                        "host", "10.20.30.40",
                        "cluster", "janus"
                ),
                Map.of(
                        "summary", "Загрузка процессора 95% на узле",
                        "runbook_url", "https://wiki.internal/janus/cpu"
                ),
                "http://vmalert/cpu", t1, t1.plusSeconds(300), t1, t1, null
        );
        var janusHostAlert = new AlertRecord(
                null, "janus", "fp-janus-host", "DiskSpaceLow", "warning", "stage-eu", "storage",
                AlertState.ACTIVE, List.of(), List.of(),
                Map.of("alertname", "DiskSpaceLow", "instance", "janus-db-02.stage.local:9100"),
                Map.of("summary", "Заполнение диска 90%"),
                "http://vmalert/disk", t1, t1.plusSeconds(300), t1, t1, null
        );
        var janusNameOnlyAlert = new AlertRecord(
                null, "janus", "fp-janus-name", "JanusApiDown", "critical", "radcom-prod", "api",
                AlertState.ACTIVE, List.of(), List.of(),
                Map.of("alertname", "JanusApiDown", "instance", "worker-05:9100"),
                Map.of("summary", "API недоступен"),
                "http://vmalert/api", t1, t1.plusSeconds(300), t1, t1, null
        );

        repository.upsertBatch(List.of(cpuAlert, janusHostAlert, janusNameOnlyAlert));

        // Поиск по части CamelCase-имени алерта
        var byPartialName = repository.findActive(new AlertFilter(null, null, null, null, "cpu", null, null, null, null));
        assertThat(byPartialName.items()).extracting(AlertRecord::fingerprint).containsExactly("fp-cpu");

        // Поиск по части хоста и IP-адреса
        var byHostPart = repository.findActive(new AlertFilter(null, null, null, null, "node-01", null, null, null, null));
        assertThat(byHostPart.items()).extracting(AlertRecord::fingerprint).containsExactly("fp-cpu");

        var byIpPart = repository.findActive(new AlertFilter(null, null, null, null, "10.20", null, null, null, null));
        assertThat(byIpPart.items()).extracting(AlertRecord::fingerprint).containsExactly("fp-cpu");

        // Поиск по кириллической подстроке и спецсимволам % / _ (без трактовки как LIKE-wildcard)
        var byCyrillic = repository.findActive(new AlertFilter(null, null, null, null, "диск", null, null, null, null));
        assertThat(byCyrillic.items()).extracting(AlertRecord::fingerprint).containsExactly("fp-janus-host");

        var byPercentLiteral = repository.findActive(new AlertFilter(null, null, null, null, "95%", null, null, null, null));
        assertThat(byPercentLiteral.items()).extracting(AlertRecord::fingerprint).containsExactly("fp-cpu");

        var byUnderscoreLiteral = repository.findActive(new AlertFilter(null, null, null, null, "prod_back", null, null, null, null));
        assertThat(byUnderscoreLiteral.items()).extracting(AlertRecord::fingerprint).containsExactly("fp-cpu");

        // Многословный запрос из разных полей
        var byMultiToken = repository.findActive(new AlertFilter(null, null, null, null, "cpu 10.20", null, null, null, null));
        assertThat(byMultiToken.items()).extracting(AlertRecord::fingerprint).containsExactly("fp-cpu");

        // Общий поиск НЕ цепляет скрытые поля (source_id, alert_group, labels.cluster, annotations.runbook_url)
        var byJanusGeneral = repository.findActive(new AlertFilter("janus", null, null, null, "janus", null, null, null, null));
        assertThat(byJanusGeneral.items())
                .extracting(AlertRecord::fingerprint)
                .containsExactlyInAnyOrder("fp-janus-host", "fp-janus-name");

        // Префиксы host: и instance: ищут строго по хостовым меткам (и не цепляют alert_name/summary)
        var byHostPrefix = repository.findActive(new AlertFilter("janus", null, null, null, "host:janus", null, null, null, null));
        assertThat(byHostPrefix.items()).extracting(AlertRecord::fingerprint).containsExactly("fp-janus-host");

        var byInstancePrefix = repository.findActive(new AlertFilter("janus", null, null, null, "instance:janus-db", null, null, null, null));
        assertThat(byInstancePrefix.items()).extracting(AlertRecord::fingerprint).containsExactly("fp-janus-host");

        // Комбинация host: + обычный токен
        var byHostAndText = repository.findActive(new AlertFilter(null, null, null, null, "host:janus диск", null, null, null, null));
        assertThat(byHostAndText.items()).extracting(AlertRecord::fingerprint).containsExactly("fp-janus-host");

        // Незавершённый префикс host: без значения не обнуляет выдачу
        var byEmptyHostPrefix = repository.findActive(new AlertFilter(null, null, null, null, "host:", null, null, null, null));
        assertThat(byEmptyHostPrefix.items()).hasSize(3);

        // Проверка того же поиска в архиве
        repository.resolveMissing("janus", List.of(janusHostAlert, janusNameOnlyAlert), t2);
        var archiveByPartial = repository.findArchive(
                new AlertFilter(null, List.of(AlertState.RESOLVED), null, null, "host:prod.internal", null, null, null, null),
                0, 20
        );
        assertThat(archiveByPartial.totalElements()).isEqualTo(1);
        assertThat(archiveByPartial.items().getFirst().fingerprint()).isEqualTo("fp-cpu");
    }

    @Test
    void recomputesStoredEnvsForExistingActiveAndResolvedAlerts() {
        Instant t1 = Instant.parse("2026-12-15T09:00:00Z");
        Instant t2 = Instant.parse("2026-12-15T09:05:00Z");

        var kafkaArchived = new AlertRecord(
                null, "kafka", "fp-kafka-1", "UnderReplicated", "critical",
                null, "kafka-group", AlertState.ACTIVE, List.of(), List.of(),
                Map.of("alertname", "UnderReplicated", "kafka_cluster", "kafka-prod"),
                Map.of(), null, t1, null, t1, t1, null
        );
        var k3sActive = new AlertRecord(
                null, "k3s", "fp-k3s-1", "PodCrashLoop", "warning",
                "legacy-env", "k8s-group", AlertState.ACTIVE, List.of(), List.of(),
                Map.of("alertname", "PodCrashLoop", "namespace", "payments"),
                Map.of(), null, t1, null, t1, t1, null
        );

        repository.upsertBatch(List.of(kafkaArchived, k3sActive));
        repository.resolveMissing("kafka", List.of(), t2);

        assertThat(repository.listEnvironments()).containsExactly("legacy-env");

        var props = new AppProperties(
                new AppProperties.PollerProperties(Duration.ofSeconds(30), Duration.ofSeconds(10), false),
                new AppProperties.RetentionProperties(true, Duration.ofDays(90), "0 0 * * * *"),
                new AppProperties.InstanceColumnProperties(null, null, List.of("kafka_cluster", "namespace", "env")),
                List.of()
        );
        int updated = repository.recomputeEnvironments(new InstanceColumnResolver(props));

        assertThat(updated).isEqualTo(2);
        assertThat(repository.listEnvironments()).containsExactly("kafka-prod", "payments");

        var archiveByNewEnv = repository.findArchive(
                new AlertFilter(null, List.of(AlertState.RESOLVED), null, "kafka-prod", null, null, null, null, null),
                0, 20
        );
        assertThat(archiveByNewEnv.totalElements()).isEqualTo(1);
        assertThat(archiveByNewEnv.items().getFirst().fingerprint()).isEqualTo("fp-kafka-1");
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

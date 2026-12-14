package com.alertviewer.repository;

import com.alertviewer.domain.AlertRecord;
import com.alertviewer.domain.AlertState;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TransientAlertStorageTest {

    @Test
    void sortsActiveAlertsBySeverityPriorityThenStartsAtDesc() {
        TransientAlertStorage storage = new TransientAlertStorage();
        Instant t1 = Instant.parse("2026-12-10T10:00:00Z");
        Instant t2 = Instant.parse("2026-12-10T11:00:00Z");

        storage.reconcileSnapshot("src-1", List.of(
                alert("src-1", "fp-info", "InfoAlert", "info", "prod", "grp-a", t2),
                alert("src-1", "fp-warn", "WarnAlert", "warning", "prod", "grp-a", t2),
                alert("src-1", "fp-crit-old", "CritOld", "critical", "prod", "grp-a", t1),
                alert("src-1", "fp-crit-new", "CritNew", "critical", "prod", "grp-a", t2),
                alert("src-1", "fp-other", "OtherAlert", "custom", "prod", "grp-a", t2)
        ), t2);

        ActiveAlertsResult result = storage.queryActive(
                new AlertFilter(null, null, null, null, null, null, null, null, "severity_desc")
        );

        assertThat(result.items())
                .extracting(AlertRecord::alertName)
                .containsExactly("CritNew", "CritOld", "WarnAlert", "InfoAlert", "OtherAlert");
    }

    @Test
    void matchesQueryAcrossEnvAndAlertGroup() {
        TransientAlertStorage storage = new TransientAlertStorage();
        Instant t1 = Instant.parse("2026-12-10T10:00:00Z");

        storage.reconcileSnapshot("src-1", List.of(
                alert("src-1", "fp-1", "CpuHigh", "warning", "radcom-prod", "hdfs-alerting", t1),
                alert("src-1", "fp-2", "MemHigh", "warning", "stage-env", "kafka-alerting", t1)
        ), t1);

        var byEnv = storage.queryActive(new AlertFilter(null, null, null, null, "radcom", null, null, null, null));
        assertThat(byEnv.items()).extracting(AlertRecord::fingerprint).containsExactly("fp-1");

        var byGroup = storage.queryActive(new AlertFilter(null, null, null, null, "kafka-alerting", null, null, null, null));
        assertThat(byGroup.items()).extracting(AlertRecord::fingerprint).containsExactly("fp-2");

        var byMultiToken = storage.queryActive(new AlertFilter(null, null, null, null, "cpu radcom", null, null, null, null));
        assertThat(byMultiToken.items()).extracting(AlertRecord::fingerprint).containsExactly("fp-1");
    }

    @Test
    void countsResolvedAlertsByDisappearedKeysRatherThanListSizeDiff() {
        TransientAlertStorage storage = new TransientAlertStorage();
        Instant t1 = Instant.parse("2026-12-10T10:00:00Z");
        Instant t2 = Instant.parse("2026-12-10T10:01:00Z");

        storage.reconcileSnapshot("src-1", List.of(
                alert("src-1", "fp-1", "Alert1", "critical", "prod", "grp", t1),
                alert("src-1", "fp-2", "Alert2", "warning", "prod", "grp", t1)
        ), t1);

        // fp-2 ушёл, но появился fp-3: размер списка прежний (2), но 1 алерт зарезолвился
        AlertStorage.SyncOutcome outcome = storage.reconcileSnapshot("src-1", List.of(
                alert("src-1", "fp-1", "Alert1", "critical", "prod", "grp", t1),
                alert("src-1", "fp-3", "Alert3", "info", "prod", "grp", t2)
        ), t2);

        assertThat(outcome.upsertedCount()).isEqualTo(2);
        assertThat(outcome.resolvedCount()).isEqualTo(1);
    }

    @Test
    void deduplicatesOpenAlertByFingerprintWhenStartsAtVariesAcrossReplicas() {
        TransientAlertStorage storage = new TransientAlertStorage();
        Instant starts1 = Instant.parse("2026-12-02T16:15:00Z");
        Instant starts2 = Instant.parse("2026-12-02T15:44:00Z");
        Instant sync1 = Instant.parse("2026-12-11T02:00:00Z");
        Instant sync2 = Instant.parse("2026-12-11T02:00:30Z");

        var first = storage.reconcileSnapshot("src-1", List.of(
                alert("src-1", "fp-ha", "DeadMansSwitch", "none", "prod", "grp", starts1)
        ), sync1);
        var id1 = storage.queryActive(new AlertFilter(null, null, null, null, null, null, null, null, null))
                .items().getFirst().id();

        var second = storage.reconcileSnapshot("src-1", List.of(
                alert("src-1", "fp-ha", "DeadMansSwitch", "none", "prod", "grp", starts2)
        ), sync2);
        var active = storage.queryActive(new AlertFilter(null, null, null, null, null, null, null, null, null));

        assertThat(first.resolvedCount()).isZero();
        assertThat(second.resolvedCount()).isZero();
        assertThat(active.items()).hasSize(1);
        assertThat(active.items().getFirst().id()).isEqualTo(id1);
        assertThat(active.items().getFirst().startsAt()).isEqualTo(starts1);
    }

    private static AlertRecord alert(
            String sourceId, String fp, String name, String severity, String env, String group, Instant startsAt
    ) {
        return new AlertRecord(
                null,
                sourceId,
                fp,
                name,
                severity,
                env,
                group,
                AlertState.ACTIVE,
                List.of(),
                List.of(),
                Map.of("alertname", name),
                Map.of("summary", name + " summary"),
                null,
                startsAt,
                null,
                startsAt,
                startsAt,
                null
        );
    }
}

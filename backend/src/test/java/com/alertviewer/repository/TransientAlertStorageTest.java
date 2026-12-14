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
    void matchesQueryAcrossVisibleFieldsAndHostPrefixIgnoringHiddenMetadata() {
        TransientAlertStorage storage = new TransientAlertStorage();
        Instant t1 = Instant.parse("2026-12-10T10:00:00Z");

        var hiddenJanus = new AlertRecord(
                null, "janus", "fp-1", "CpuHigh", "warning", "radcom-prod", "janus-alerting",
                AlertState.ACTIVE, List.of(), List.of(),
                Map.of("alertname", "CpuHigh", "instance", "worker-01:9100", "cluster", "janus"),
                Map.of("summary", "CpuHigh summary", "runbook_url", "https://wiki/janus"),
                null, t1, null, t1, t1, null
        );
        var hostJanus = new AlertRecord(
                null, "janus", "fp-2", "MemHigh", "warning", "stage-env", "kafka-alerting",
                AlertState.ACTIVE, List.of(), List.of(),
                Map.of("alertname", "MemHigh", "instance", "janus-node-02:9100"),
                Map.of("summary", "MemHigh summary"),
                null, t1, null, t1, t1, null
        );
        var nameJanus = new AlertRecord(
                null, "janus", "fp-3", "JanusDown", "critical", "radcom-prod", "api",
                AlertState.ACTIVE, List.of(), List.of(),
                Map.of("alertname", "JanusDown", "instance", "worker-03:9100"),
                Map.of("summary", "Service down"),
                null, t1, null, t1, t1, null
        );

        storage.reconcileSnapshot("janus", List.of(hiddenJanus, hostJanus, nameJanus), t1);

        var byEnv = storage.queryActive(new AlertFilter(null, null, null, null, "radcom", null, null, null, null));
        assertThat(byEnv.items()).extracting(AlertRecord::fingerprint).containsExactlyInAnyOrder("fp-1", "fp-3");

        var byMultiToken = storage.queryActive(new AlertFilter(null, null, null, null, "cpu radcom", null, null, null, null));
        assertThat(byMultiToken.items()).extracting(AlertRecord::fingerprint).containsExactly("fp-1");

        // Скрытые cluster / alertGroup / runbook_url не дают ложного срабатывания
        var byJanusGeneral = storage.queryActive(new AlertFilter("janus", null, null, null, "janus", null, null, null, null));
        assertThat(byJanusGeneral.items()).extracting(AlertRecord::fingerprint).containsExactlyInAnyOrder("fp-2", "fp-3");

        // Префиксы host: и instance: ищут только по хостовым меткам
        var byHostPrefix = storage.queryActive(new AlertFilter("janus", null, null, null, "host:janus", null, null, null, null));
        assertThat(byHostPrefix.items()).extracting(AlertRecord::fingerprint).containsExactly("fp-2");

        var byInstancePrefix = storage.queryActive(new AlertFilter("janus", null, null, null, "instance:janus-node", null, null, null, null));
        assertThat(byInstancePrefix.items()).extracting(AlertRecord::fingerprint).containsExactly("fp-2");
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

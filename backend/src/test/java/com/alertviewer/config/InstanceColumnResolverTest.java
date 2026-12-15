package com.alertviewer.config;

import com.alertviewer.domain.AlertRecord;
import com.alertviewer.domain.AlertState;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class InstanceColumnResolverTest {

    private static AppProperties.PollerProperties poller() {
        return new AppProperties.PollerProperties(Duration.ofSeconds(30), Duration.ofSeconds(10), false);
    }

    private static AppProperties.RetentionProperties retention() {
        return new AppProperties.RetentionProperties(true, Duration.ofDays(90), "0 0 * * * *");
    }

    private static AppProperties.AlertSourceProperties source(
            String id,
            String name,
            AppProperties.InstanceColumnProperties instanceColumn
    ) {
        return new AppProperties.AlertSourceProperties(
                id,
                name,
                "http://localhost:9093",
                List.of(),
                true,
                true,
                true,
                false,
                List.of(),
                true,
                instanceColumn
        );
    }

    private static AlertRecord alert(
            String sourceId,
            String env,
            String alertGroup,
            Map<String, String> labels,
            Map<String, String> annotations
    ) {
        Instant now = Instant.parse("2026-12-15T10:00:00Z");
        return new AlertRecord(
                1L,
                sourceId,
                "fp-1",
                "HighLatency",
                "critical",
                env,
                alertGroup,
                AlertState.ACTIVE,
                List.of(),
                List.of(),
                labels,
                annotations,
                null,
                now,
                null,
                now,
                now,
                null
        );
    }

    @Test
    void usesBuiltInDefaultsWhenNotConfigured() {
        var resolver = InstanceColumnResolver.defaults();
        var record = alert(
                "s1",
                "prod",
                "grp",
                Map.of("instance", "node-1:9100", "env", "prod"),
                Map.of()
        );

        assertThat(resolver.globalTitle()).isEqualTo("Instance / Env");
        assertThat(resolver.titleForSource("s1")).isEqualTo("Instance / Env");
        assertThat(resolver.resolvePrimary(record)).isEqualTo("node-1:9100");
        assertThat(resolver.resolveSecondary(record)).isEqualTo("prod");
    }

    @Test
    void mergesGlobalAndPerSourceConfigurationWithInheritance() {
        var global = new AppProperties.InstanceColumnProperties(
                "Host / Cluster",
                List.of("instance", "host", "pod"),
                List.of("env", "namespace")
        );
        var kafkaOverride = new AppProperties.InstanceColumnProperties(
                "Broker / Kafka",
                null,
                List.of("kafka_cluster", "env")
        );
        var props = new AppProperties(
                poller(),
                retention(),
                global,
                List.of(
                        source("k3s", "k3s Cluster", null),
                        source("kafka", "Kafka Prod", kafkaOverride)
                )
        );
        var resolver = new InstanceColumnResolver(props);

        assertThat(resolver.globalTitle()).isEqualTo("Host / Cluster");
        assertThat(resolver.titleForSource("k3s")).isEqualTo("Host / Cluster");
        assertThat(resolver.titleForSource("kafka")).isEqualTo("Broker / Kafka");
        assertThat(resolver.titleForSource("unknown-source")).isEqualTo("Host / Cluster");

        var k3sAlert = alert(
                "k3s",
                null,
                "k8s-pods",
                Map.of("instance", "   ", "pod", "api-7f8b", "namespace", "payments"),
                Map.of()
        );
        assertThat(resolver.resolvePrimary(k3sAlert)).isEqualTo("api-7f8b");
        assertThat(resolver.resolveSecondary(k3sAlert)).isEqualTo("payments");

        var kafkaAlert = alert(
                "kafka",
                "kafka-prod",
                "kafka-brokers",
                Map.of("host", "broker-01", "kafka_cluster", "kafka-prod", "env", "prod"),
                Map.of()
        );
        assertThat(resolver.resolvePrimary(kafkaAlert)).isEqualTo("broker-01");
        assertThat(resolver.resolveSecondary(kafkaAlert)).isEqualTo("kafka-prod");
    }

    @Test
    void respectsExplicitEmptyListToHideLineWithoutInheritingGlobal() {
        var global = new AppProperties.InstanceColumnProperties(
                "Instance / Env",
                List.of("instance"),
                List.of("env")
        );
        var hideSecondary = new AppProperties.InstanceColumnProperties(
                "Node",
                null,
                List.of()
        );
        var props = new AppProperties(
                poller(),
                retention(),
                global,
                List.of(source("s1", "Source 1", hideSecondary))
        );
        var resolver = new InstanceColumnResolver(props);
        var record = alert("s1", "prod", "grp", Map.of("instance", "n1", "env", "prod"), Map.of());

        assertThat(resolver.resolvePrimary(record)).isEqualTo("n1");
        assertThat(resolver.resolveSecondary(record)).isNull();
    }

    @Test
    void supportsLabelsAnnotationsAndAlertMetaFields() {
        var cfg = new AppProperties.InstanceColumnProperties(
                "Target / Source",
                List.of("annotations.target_host", "labels.sourceName", "sourceName"),
                List.of("alertGroup", "sourceId")
        );
        var props = new AppProperties(
                poller(),
                retention(),
                null,
                List.of(
                        source("s-ann", "Annotation Source", cfg),
                        source("s-meta", "Meta Source", new AppProperties.InstanceColumnProperties(
                                null,
                                List.of("sourceName"),
                                List.of("annotations.cluster", "severity")
                        ))
                )
        );
        var resolver = new InstanceColumnResolver(props);

        var fromAnnotation = alert(
                "s-ann",
                null,
                "storage-alerts",
                Map.of("sourceName", "label-value"),
                Map.of("target_host", "  db-primary-01  ")
        );
        assertThat(resolver.resolvePrimary(fromAnnotation)).isEqualTo("db-primary-01");
        assertThat(resolver.resolveSecondary(fromAnnotation)).isEqualTo("storage-alerts");

        var fromExplicitLabel = alert(
                "s-ann",
                null,
                null,
                Map.of("sourceName", "explicit-label"),
                Map.of()
        );
        assertThat(resolver.resolvePrimary(fromExplicitLabel)).isEqualTo("explicit-label");
        assertThat(resolver.resolveSecondary(fromExplicitLabel)).isEqualTo("s-ann");

        var fromMeta = alert("s-meta", null, null, Map.of(), Map.of());
        assertThat(resolver.resolvePrimary(fromMeta)).isEqualTo("Meta Source");
        assertThat(resolver.resolveSecondary(fromMeta)).isEqualTo("critical");

        var envFallback = alert("unknown", "stored-env", null, Map.of(), Map.of());
        assertThat(resolver.resolveSecondary(envFallback)).isEqualTo("stored-env");
    }
}

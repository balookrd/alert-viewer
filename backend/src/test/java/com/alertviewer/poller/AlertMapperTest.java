package com.alertviewer.poller;

import com.alertviewer.config.AppProperties;
import com.alertviewer.config.InstanceColumnResolver;
import com.alertviewer.domain.AlertRecord;
import com.alertviewer.domain.AlertState;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AlertMapperTest {

    private final AlertMapper mapper = new AlertMapper();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void mapsRealAlertmanagerV2PayloadWithSuppressedStateAndAnnotationSeverity() throws Exception {
        String json = """
                [
                  {
                    "annotations": {
                      "severity": "critical",
                      "summary": "radcom-prod: node exporter down",
                      "description": "Details here"
                    },
                    "endsAt": "2026-12-10T23:29:00.000+03:00",
                    "fingerprint": "002017a9a63b2923",
                    "startsAt": "2026-12-08T21:31:00.000+03:00",
                    "status": {
                      "inhibitedBy": [],
                      "silencedBy": ["4fd0723c-175a-4428-aa5c-10f7ec9a2608"],
                      "state": "suppressed"
                    },
                    "updatedAt": "2026-12-10T23:26:19.204+03:00",
                    "generatorURL": "http://vmalert.example.internal:8880/vmalert/alert?group_id=1",
                    "labels": {
                      "alertgroup": "node-radcom-prod-alerting",
                      "alertname": "CRITICAL Сервер не отдает метрики node exporter",
                      "env": "radcom-prod",
                      "instance": "node-140.example.internal:9100"
                    }
                  }
                ]
                """;

        List<AlertmanagerAlertDto> dtos = objectMapper.readValue(json, new TypeReference<>() {});
        Instant syncTime = Instant.parse("2026-12-10T20:30:00Z");

        AlertRecord record = mapper.toDomain("radcom-prod", dtos.getFirst(), syncTime);

        assertThat(record.sourceId()).isEqualTo("radcom-prod");
        assertThat(record.fingerprint()).isEqualTo("002017a9a63b2923");
        assertThat(record.severity()).isEqualTo("critical");
        assertThat(record.env()).isEqualTo("radcom-prod");
        assertThat(record.alertGroup()).isEqualTo("node-radcom-prod-alerting");
        assertThat(record.state()).isEqualTo(AlertState.SUPPRESSED);
        assertThat(record.silencedBy()).containsExactly("4fd0723c-175a-4428-aa5c-10f7ec9a2608");
        assertThat(record.startsAt()).isEqualTo(Instant.parse("2026-12-08T18:31:00Z"));
        assertThat(record.endsAt()).isEqualTo(Instant.parse("2026-12-10T20:29:00Z"));
        assertThat(record.lastSeenAt()).isEqualTo(syncTime);
    }

    @Test
    void computesFallbackFingerprintAndNormalizesZeroEndsAt() {
        var dto = new AlertmanagerAlertDto(
                null,
                Map.of("alertname", "HighCPU", "severity", "WARNING"),
                Map.of(),
                "2026-12-10T10:00:00Z",
                "0001-01-01T00:00:00Z",
                null,
                null,
                new AlertmanagerAlertDto.StatusDto("active", List.of(), List.of())
        );

        Instant syncTime = Instant.parse("2026-12-10T10:05:00Z");
        AlertRecord record = mapper.toDomain("default", dto, syncTime);

        assertThat(record.fingerprint()).hasSize(64);
        assertThat(record.severity()).isEqualTo("warning");
        assertThat(record.state()).isEqualTo(AlertState.ACTIVE);
        assertThat(record.endsAt()).isNull();
    }

    @Test
    void resolvesEnvUsingConfiguredSecondaryKeys() {
        var props = new AppProperties(
                new AppProperties.PollerProperties(Duration.ofSeconds(30), Duration.ofSeconds(10), false),
                new AppProperties.RetentionProperties(true, Duration.ofDays(90), "0 0 * * * *"),
                new AppProperties.InstanceColumnProperties(null, null, List.of("kafka_cluster", "env")),
                List.of()
        );
        var configuredMapper = new AlertMapper(new InstanceColumnResolver(props));
        var dto = new AlertmanagerAlertDto(
                "fp-kafka",
                Map.of("alertname", "BrokerDown", "kafka_cluster", "kafka-prod", "env", "fallback-env"),
                Map.of(),
                "2026-12-15T10:00:00Z",
                null,
                null,
                null,
                new AlertmanagerAlertDto.StatusDto("active", List.of(), List.of())
        );

        AlertRecord record = configuredMapper.toDomain("kafka", dto, Instant.parse("2026-12-15T10:05:00Z"));
        assertThat(record.env()).isEqualTo("kafka-prod");
    }
}

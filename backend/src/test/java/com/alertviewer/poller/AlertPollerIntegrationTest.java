package com.alertviewer.poller;

import com.alertviewer.domain.AlertState;
import com.alertviewer.repository.AlertFilter;
import com.alertviewer.repository.AlertRepository;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "app.poller.initial-sync-on-startup=false",
        "app.poller.interval=PT1H"
})
@Testcontainers
class AlertPollerIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:19-alpine");

    static final MockWebServer mockServer = new MockWebServer();

    static {
        try {
            mockServer.start();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("app.sources[0].id", () -> "test-src");
        registry.add("app.sources[0].name", () -> "Test Source");
        registry.add("app.sources[0].base-url", () -> mockServer.url("/").toString());
        registry.add("app.sources[0].active", () -> "true");
        registry.add("app.sources[0].silenced", () -> "true");
        registry.add("app.sources[0].inhibited", () -> "true");
        registry.add("app.sources[0].unprocessed", () -> "false");
        registry.add("app.sources[0].filters[0]", () -> "env=radcom-prod");
        registry.add("app.sources[0].enabled", () -> "true");
    }

    @AfterAll
    static void shutdownServer() throws IOException {
        mockServer.shutdown();
    }

    @Autowired
    AlertPollerService pollerService;

    @Autowired
    AlertRepository alertRepository;

    @Autowired
    SourceStatusRegistry statusRegistry;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetDb() {
        jdbcTemplate.execute("TRUNCATE TABLE alerts RESTART IDENTITY");
    }

    @Test
    void pollsAlertsReconcilesMissingAndProtectsAgainstSourceErrors() {
        String body1 = """
                [
                  {
                    "fingerprint": "fp-1",
                    "startsAt": "2026-12-10T10:00:00Z",
                    "endsAt": "2026-12-10T10:05:00Z",
                    "updatedAt": "2026-12-10T10:01:00Z",
                    "status": { "state": "active", "silencedBy": [], "inhibitedBy": [] },
                    "labels": { "alertname": "NodeDown", "env": "radcom-prod" },
                    "annotations": { "severity": "critical", "summary": "Node down" }
                  },
                  {
                    "fingerprint": "fp-2",
                    "startsAt": "2026-12-10T10:00:00Z",
                    "endsAt": "2026-12-10T10:05:00Z",
                    "status": { "state": "suppressed", "silencedBy": ["s1"], "inhibitedBy": [] },
                    "labels": { "alertname": "DiskWarn", "env": "radcom-prod" },
                    "annotations": { "severity": "warning", "summary": "Disk warn" }
                  }
                ]
                """;
        mockServer.enqueue(new MockResponse().setBody(body1).addHeader("Content-Type", "application/json"));

        pollerService.syncAll();

        var open = alertRepository.findActive(new AlertFilter(null, null, null, null, null, null, null, null, null));
        assertThat(open.items()).hasSize(2);
        assertThat(statusRegistry.getById("test-src")).get()
                .extracting(SourceStatus::syncState)
                .isEqualTo(SourceStatus.SyncState.OK);

        // Ошибка источника НЕ должна резолвить открытые алерты
        mockServer.enqueue(new MockResponse().setResponseCode(502).setBody("Bad Gateway"));
        pollerService.syncAll();

        assertThat(statusRegistry.getById("test-src")).get()
                .extracting(SourceStatus::syncState)
                .isEqualTo(SourceStatus.SyncState.ERROR);
        assertThat(alertRepository.findActive(new AlertFilter(null, null, null, null, null, null, null, null, null)).items())
                .hasSize(2);

        // В следующем успешном снимке остался только fp-1 -> fp-2 должен стать RESOLVED
        String body2 = """
                [
                  {
                    "fingerprint": "fp-1",
                    "startsAt": "2026-12-10T10:00:00Z",
                    "endsAt": "2026-12-10T10:10:00Z",
                    "status": { "state": "active", "silencedBy": [], "inhibitedBy": [] },
                    "labels": { "alertname": "NodeDown", "env": "radcom-prod" },
                    "annotations": { "severity": "critical", "summary": "Node down" }
                  }
                ]
                """;
        mockServer.enqueue(new MockResponse().setBody(body2).addHeader("Content-Type", "application/json"));
        pollerService.syncAll();

        assertThat(alertRepository.findActive(new AlertFilter(null, null, null, null, null, null, null, null, null)).items())
                .hasSize(1);
        var resolved = alertRepository.findArchive(
                new AlertFilter(null, List.of(AlertState.RESOLVED), null, null, null, null, null, null, null),
                0, 10
        );
        assertThat(resolved.totalElements()).isEqualTo(1);
        assertThat(resolved.items().getFirst().fingerprint()).isEqualTo("fp-2");
    }
}

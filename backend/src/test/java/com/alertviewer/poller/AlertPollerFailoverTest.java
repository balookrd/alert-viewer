package com.alertviewer.poller;

import com.alertviewer.repository.AlertFilter;
import com.alertviewer.repository.AlertStorage;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "app.storage.mode=memory",
        "app.poller.initial-sync-on-startup=false",
        "app.poller.interval=PT1H"
})
class AlertPollerFailoverTest {

    static final MockWebServer host1 = new MockWebServer();
    static final MockWebServer host2 = new MockWebServer();

    static {
        try {
            host1.start();
            host2.start();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static String host1Url() {
        String raw = host1.url("/").toString();
        return raw.substring(0, raw.length() - 1);
    }

    private static String host2Url() {
        String raw = host2.url("/").toString();
        return raw.substring(0, raw.length() - 1);
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("app.sources[0].id", () -> "cluster-a");
        registry.add("app.sources[0].name", () -> "Cluster A");
        registry.add("app.sources[0].base-urls[0]", AlertPollerFailoverTest::host1Url);
        registry.add("app.sources[0].base-urls[1]", AlertPollerFailoverTest::host2Url);
        registry.add("app.sources[0].active", () -> "true");
        registry.add("app.sources[0].silenced", () -> "true");
        registry.add("app.sources[0].inhibited", () -> "true");
        registry.add("app.sources[0].unprocessed", () -> "false");
        registry.add("app.sources[0].filters[0]", () -> "env=a");
        registry.add("app.sources[0].enabled", () -> "true");

        registry.add("app.sources[1].id", () -> "cluster-b");
        registry.add("app.sources[1].name", () -> "Cluster B");
        registry.add("app.sources[1].base-urls[0]", AlertPollerFailoverTest::host1Url);
        registry.add("app.sources[1].base-urls[1]", AlertPollerFailoverTest::host2Url);
        registry.add("app.sources[1].active", () -> "true");
        registry.add("app.sources[1].silenced", () -> "true");
        registry.add("app.sources[1].inhibited", () -> "true");
        registry.add("app.sources[1].unprocessed", () -> "false");
        registry.add("app.sources[1].filters[0]", () -> "env=b");
        registry.add("app.sources[1].enabled", () -> "true");
    }

    @AfterAll
    static void shutdownServers() throws IOException {
        host1.shutdown();
        host2.shutdown();
    }

    @Autowired
    AlertPollerService pollerService;

    @Autowired
    SourceStatusRegistry statusRegistry;

    @Autowired
    AlertStorage alertStorage;

    private static String singleAlertJson(String fp, String env) {
        return """
                [
                  {
                    "fingerprint": "%s",
                    "startsAt": "2026-12-10T10:00:00Z",
                    "endsAt": "2026-12-10T10:05:00Z",
                    "status": { "state": "active", "silencedBy": [], "inhibitedBy": [] },
                    "labels": { "alertname": "NodeDown", "env": "%s" },
                    "annotations": { "severity": "critical", "summary": "Node down" }
                  }
                ]
                """.formatted(fp, env);
    }

    @Test
    void failsOverToReplicaSticksToItSharesPoolAcrossSourcesAndReportsAllErrors() {
        // 1. cluster-a: host1 падает (503) -> failover на host2 (200)
        host1.enqueue(new MockResponse().setResponseCode(503).setBody("Unavailable"));
        host2.enqueue(new MockResponse().setBody(singleAlertJson("fp-a1", "a")).addHeader("Content-Type", "application/json"));

        var statusA = pollerService.syncSource("cluster-a").orElseThrow();
        assertThat(statusA.syncState()).isEqualTo(SourceStatus.SyncState.OK);
        assertThat(statusA.baseUrl()).isEqualTo(host2Url());
        assertThat(statusA.baseUrls()).containsExactly(host1Url(), host2Url());
        assertThat(host1.getRequestCount()).isEqualTo(1);
        assertThat(host2.getRequestCount()).isEqualTo(1);

        // 2. cluster-b использует тот же пул хостов -> сразу идёт на sticky host2, не дёргая host1
        host2.enqueue(new MockResponse().setBody(singleAlertJson("fp-b1", "b")).addHeader("Content-Type", "application/json"));

        var statusB = pollerService.syncSource("cluster-b").orElseThrow();
        assertThat(statusB.syncState()).isEqualTo(SourceStatus.SyncState.OK);
        assertThat(statusB.baseUrl()).isEqualTo(host2Url());
        assertThat(host1.getRequestCount()).isEqualTo(1);
        assertThat(host2.getRequestCount()).isEqualTo(2);

        // 3. Повторный опрос cluster-a -> sticky на host2 (host1 снова не дёргается)
        host2.enqueue(new MockResponse().setBody(singleAlertJson("fp-a1", "a")).addHeader("Content-Type", "application/json"));
        pollerService.syncSource("cluster-a");
        assertThat(host1.getRequestCount()).isEqualTo(1);
        assertThat(host2.getRequestCount()).isEqualTo(3);

        // 4. host2 падает (502) -> возвращаемся на host1 (200) и прилипаем к host1
        host2.enqueue(new MockResponse().setResponseCode(502).setBody("Bad Gateway"));
        host1.enqueue(new MockResponse().setBody(singleAlertJson("fp-a1", "a")).addHeader("Content-Type", "application/json"));

        var statusAfterFallback = pollerService.syncSource("cluster-a").orElseThrow();
        assertThat(statusAfterFallback.syncState()).isEqualTo(SourceStatus.SyncState.OK);
        assertThat(statusAfterFallback.baseUrl()).isEqualTo(host1Url());
        assertThat(host2.getRequestCount()).isEqualTo(4);
        assertThat(host1.getRequestCount()).isEqualTo(2);

        // 5. Падают оба хоста -> статус ERROR с упоминанием обоих хостов, активные алерты сохраняются
        host1.enqueue(new MockResponse().setResponseCode(500).setBody("Boom 1"));
        host2.enqueue(new MockResponse().setResponseCode(504).setBody("Boom 2"));

        var errorStatus = pollerService.syncSource("cluster-a").orElseThrow();
        assertThat(errorStatus.syncState()).isEqualTo(SourceStatus.SyncState.ERROR);
        assertThat(errorStatus.lastError())
                .contains(host1Url())
                .contains(host2Url());
        assertThat(alertStorage.queryActive(new AlertFilter("cluster-a", null, null, null, null, null, null, null, null)).items())
                .hasSize(1);
    }
}

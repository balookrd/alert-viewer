package com.alertviewer.api;

import com.alertviewer.repository.AlertRepository;
import com.alertviewer.repository.AlertStorage;
import com.alertviewer.repository.TransientAlertStorage;
import com.alertviewer.retention.ArchiveRetentionJob;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import javax.sql.DataSource;
import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.storage.mode=memory",
        "app.poller.initial-sync-on-startup=false",
        "app.poller.interval=PT1H",
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:59999/nonexistent"
})
@AutoConfigureMockMvc
class MemoryStorageIntegrationTest {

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
        registry.add("app.sources[0].id", () -> "mem-src");
        registry.add("app.sources[0].name", () -> "Memory Source");
        registry.add("app.sources[0].base-url", () -> mockServer.url("/").toString());
        registry.add("app.sources[0].active", () -> "true");
        registry.add("app.sources[0].silenced", () -> "true");
        registry.add("app.sources[0].inhibited", () -> "true");
        registry.add("app.sources[0].unprocessed", () -> "false");
        registry.add("app.sources[0].enabled", () -> "true");
    }

    @AfterAll
    static void shutdownServer() throws IOException {
        mockServer.shutdown();
    }

    @Autowired
    ApplicationContext context;

    @Autowired
    MockMvc mockMvc;

    @Test
    void startsWithoutDatabaseAndServesActiveAlertsWithHistoryDisabled() throws Exception {
        assertThat(context.getBeanNamesForType(DataSource.class)).isEmpty();
        assertThat(context.getBeanNamesForType(AlertRepository.class)).isEmpty();
        assertThat(context.getBeanNamesForType(ArchiveRetentionJob.class)).isEmpty();
        assertThat(context.getBean(AlertStorage.class)).isInstanceOf(TransientAlertStorage.class);

        String payload = """
                [
                  {
                    "fingerprint": "mem-fp-1",
                    "startsAt": "2026-12-10T12:00:00Z",
                    "endsAt": "2026-12-10T12:05:00Z",
                    "status": { "state": "active", "silencedBy": [], "inhibitedBy": [] },
                    "labels": { "alertname": "NodeDown", "env": "radcom-prod", "instance": "node-1:9100" },
                    "annotations": { "severity": "critical", "summary": "Node 1 down" }
                  }
                ]
                """;
        mockServer.enqueue(new MockResponse().setBody(payload).addHeader("Content-Type", "application/json"));

        mockMvc.perform(post("/api/sources/mem-src/sync"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.syncState").value("OK"))
                .andExpect(jsonPath("$.lastAlertCount").value(1));

        mockMvc.perform(get("/api/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.historyEnabled").value(false))
                .andExpect(jsonPath("$.activeTotal").value(1))
                .andExpect(jsonPath("$.archiveTotal").value(0));

        mockMvc.perform(get("/api/alerts/active"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].alertName").value("NodeDown"));

        mockMvc.perform(get("/api/alerts/archive"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.totalElements").value(0));
    }
}

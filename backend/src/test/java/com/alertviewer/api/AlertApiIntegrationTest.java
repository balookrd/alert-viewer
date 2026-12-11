package com.alertviewer.api;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.poller.initial-sync-on-startup=false",
        "app.poller.interval=PT1H"
})
@AutoConfigureMockMvc
@Testcontainers
class AlertApiIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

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
        registry.add("app.sources[0].id", () -> "radcom-prod");
        registry.add("app.sources[0].name", () -> "Radcom Prod");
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
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetDb() {
        jdbcTemplate.execute("TRUNCATE TABLE alerts RESTART IDENTITY");
    }

    @Test
    void syncsViaApiAndQueriesActiveArchiveAndDetails() throws Exception {
        String payload = """
                [
                  {
                    "fingerprint": "abc123",
                    "startsAt": "2026-12-10T12:00:00Z",
                    "endsAt": "2026-12-10T12:05:00Z",
                    "status": { "state": "active", "silencedBy": [], "inhibitedBy": [] },
                    "labels": { "alertname": "NodeDown", "env": "radcom-prod", "instance": "node-1:9100" },
                    "annotations": { "severity": "critical", "summary": "Node 1 down" }
                  }
                ]
                """;
        mockServer.enqueue(new MockResponse().setBody(payload).addHeader("Content-Type", "application/json"));

        mockMvc.perform(post("/api/sources/radcom-prod/sync"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.syncState").value("OK"))
                .andExpect(jsonPath("$.lastAlertCount").value(1));

        mockMvc.perform(get("/api/alerts/active").param("label", "env=radcom-prod"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].alertName").value("NodeDown"))
                .andExpect(jsonPath("$.countsBySeverity.critical").value(1));

        mockMvc.perform(get("/api/alerts/archive").param("q", "NodeDown"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get("/api/alerts/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fingerprint").value("abc123"));

        mockMvc.perform(get("/api/alerts/9999"))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/alerts/active").param("label", "badformat"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeTotal").value(1))
                .andExpect(jsonPath("$.archiveTotal").value(0));

        // После резолва алерт пропадает из active и появляется в archive и счётчике archiveTotal
        mockServer.enqueue(new MockResponse().setBody("[]").addHeader("Content-Type", "application/json"));
        mockMvc.perform(post("/api/sources/radcom-prod/sync"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastAlertCount").value(0));

        mockMvc.perform(get("/api/alerts/archive").param("q", "NodeDown"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].state").value("RESOLVED"))
                .andExpect(jsonPath("$.items[0].id").value(1));

        mockMvc.perform(get("/api/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeTotal").value(0))
                .andExpect(jsonPath("$.archiveTotal").value(1));
    }
}

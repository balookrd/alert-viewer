package com.alertviewer.api;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.storage.mode=memory",
        "app.poller.initial-sync-on-startup=false",
        "app.poller.interval=PT1H",
        "app.instance-column.title=Host / Cluster",
        "app.instance-column.primary[0]=instance",
        "app.instance-column.primary[1]=pod",
        "app.instance-column.secondary[0]=env",
        "app.instance-column.secondary[1]=namespace"
})
@AutoConfigureMockMvc
class ConfigurableInstanceColumnApiTest {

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
        registry.add("app.sources[0].id", () -> "k3s");
        registry.add("app.sources[0].name", () -> "k3s Cluster");
        registry.add("app.sources[0].base-url", () -> mockServer.url("/").toString());
        registry.add("app.sources[0].active", () -> "true");
        registry.add("app.sources[0].silenced", () -> "true");
        registry.add("app.sources[0].inhibited", () -> "true");
        registry.add("app.sources[0].unprocessed", () -> "false");
        registry.add("app.sources[0].enabled", () -> "true");

        registry.add("app.sources[1].id", () -> "kafka");
        registry.add("app.sources[1].name", () -> "Kafka Prod");
        registry.add("app.sources[1].base-url", () -> mockServer.url("/").toString());
        registry.add("app.sources[1].active", () -> "true");
        registry.add("app.sources[1].silenced", () -> "true");
        registry.add("app.sources[1].inhibited", () -> "true");
        registry.add("app.sources[1].unprocessed", () -> "false");
        registry.add("app.sources[1].enabled", () -> "true");
        registry.add("app.sources[1].instance-column.title", () -> "Broker / Cluster");
        registry.add("app.sources[1].instance-column.primary[0]", () -> "broker");
        registry.add("app.sources[1].instance-column.primary[1]", () -> "annotations.host_name");
        registry.add("app.sources[1].instance-column.secondary[0]", () -> "kafka_cluster");
    }

    @AfterAll
    static void shutdownServer() throws IOException {
        mockServer.shutdown();
    }

    @Autowired
    MockMvc mockMvc;

    @Test
    void returnsConfiguredDisplayColumnsTitlesAndResolvedEnv() throws Exception {
        String k3sPayload = """
                [
                  {
                    "fingerprint": "k3s-fp-1",
                    "startsAt": "2026-12-15T10:00:00Z",
                    "status": { "state": "active", "silencedBy": [], "inhibitedBy": [] },
                    "labels": { "alertname": "PodCrashLoop", "pod": "payments-api-1", "namespace": "payments" },
                    "annotations": { "severity": "warning", "summary": "CrashLoopBackOff" }
                  }
                ]
                """;
        String kafkaPayload = """
                [
                  {
                    "fingerprint": "kafka-fp-1",
                    "startsAt": "2026-12-15T10:01:00Z",
                    "status": { "state": "active", "silencedBy": [], "inhibitedBy": [] },
                    "labels": { "alertname": "UnderReplicated", "kafka_cluster": "kafka-prod" },
                    "annotations": { "severity": "critical", "host_name": "kafka-broker-03" }
                  }
                ]
                """;
        mockServer.enqueue(new MockResponse().setBody(k3sPayload).addHeader("Content-Type", "application/json"));
        mockServer.enqueue(new MockResponse().setBody(kafkaPayload).addHeader("Content-Type", "application/json"));

        mockMvc.perform(post("/api/sources/k3s/sync")).andExpect(status().isOk());
        mockMvc.perform(post("/api/sources/kafka/sync")).andExpect(status().isOk());

        mockMvc.perform(get("/api/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.instanceColumnTitle").value("Host / Cluster"))
                .andExpect(jsonPath("$.envs", contains("kafka-prod", "payments")))
                .andExpect(jsonPath("$.sources[0].instanceColumnTitle").value("Host / Cluster"))
                .andExpect(jsonPath("$.sources[1].instanceColumnTitle").value("Broker / Cluster"));

        mockMvc.perform(get("/api/sources"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].instanceColumnTitle").value("Host / Cluster"))
                .andExpect(jsonPath("$[1].instanceColumnTitle").value("Broker / Cluster"));

        mockMvc.perform(get("/api/alerts/active").param("sourceId", "k3s"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].env").value("payments"))
                .andExpect(jsonPath("$.items[0].displayPrimary").value("payments-api-1"))
                .andExpect(jsonPath("$.items[0].displaySecondary").value("payments"));

        mockMvc.perform(get("/api/alerts/active").param("env", "kafka-prod"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].sourceId").value("kafka"))
                .andExpect(jsonPath("$.items[0].env").value("kafka-prod"))
                .andExpect(jsonPath("$.items[0].displayPrimary").value("kafka-broker-03"))
                .andExpect(jsonPath("$.items[0].displaySecondary").value("kafka-prod"));
    }
}

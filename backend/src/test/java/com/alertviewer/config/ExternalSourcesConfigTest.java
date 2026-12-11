package com.alertviewer.config;

import com.alertviewer.AlertViewerApplication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ExternalSourcesConfigTest {

    @TempDir
    Path tempDir;

    @Test
    void loadsSourcesFromExternalAdditionalLocationWhileDefaultIsEmpty() throws Exception {
        try (var defaultCtx = new SpringApplicationBuilder(AlertViewerApplication.class)
                .web(WebApplicationType.NONE)
                .run(
                        "--app.storage.mode=memory",
                        "--app.poller.initial-sync-on-startup=false"
                )) {
            assertThat(defaultCtx.getBean(AppProperties.class).sources()).isEmpty();
        }

        Path externalFile = tempDir.resolve("sources.yml");
        Files.writeString(externalFile, """
                app:
                  sources:
                    - id: ext-vm
                      name: "External VM"
                      base-url: http://localhost:9093
                      active: true
                      silenced: true
                      inhibited: true
                      unprocessed: false
                      filters:
                        - "env=prod"
                      enabled: true
                """);

        try (var extCtx = new SpringApplicationBuilder(AlertViewerApplication.class)
                .web(WebApplicationType.NONE)
                .run(
                        "--app.storage.mode=memory",
                        "--app.poller.initial-sync-on-startup=false",
                        "--spring.config.additional-location=optional:file:" + externalFile
                )) {
            var sources = extCtx.getBean(AppProperties.class).sources();
            assertThat(sources).hasSize(1);
            assertThat(sources.getFirst().id()).isEqualTo("ext-vm");
            assertThat(sources.getFirst().baseUrl()).isEqualTo("http://localhost:9093");
            assertThat(sources.getFirst().filters()).containsExactly("env=prod");
        }
    }
}

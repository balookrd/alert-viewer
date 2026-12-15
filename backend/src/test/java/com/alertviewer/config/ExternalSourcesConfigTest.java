package com.alertviewer.config;

import com.alertviewer.AlertViewerApplication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

import org.springframework.boot.context.properties.bind.validation.BindValidationException;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
            assertThat(sources.getFirst().resolvedBaseUrls()).containsExactly("http://localhost:9093");
            assertThat(sources.getFirst().filters()).containsExactly("env=prod");
        }
    }

    @Test
    void loadsMultipleBaseUrlsAndDeduplicatesNormalizedHosts() throws Exception {
        Path externalFile = tempDir.resolve("sources-multi.yml");
        Files.writeString(externalFile, """
                app:
                  sources:
                    - id: ha-vm
                      name: "HA VM"
                      base-urls:
                        - "http://vmalert-1:9093/"
                        - "http://vmalert-2:9093"
                        - "http://vmalert-1:9093"
                      active: true
                      silenced: true
                      inhibited: true
                      unprocessed: false
                      enabled: true
                    - id: combined-vm
                      name: "Combined VM"
                      base-url: "http://vmalert-primary:9093/"
                      base-urls:
                        - "http://vmalert-secondary:9093"
                        - "http://vmalert-primary:9093"
                      active: true
                      silenced: true
                      inhibited: true
                      unprocessed: false
                      enabled: true
                """);

        try (var ctx = new SpringApplicationBuilder(AlertViewerApplication.class)
                .web(WebApplicationType.NONE)
                .run(
                        "--app.storage.mode=memory",
                        "--app.poller.initial-sync-on-startup=false",
                        "--spring.config.additional-location=optional:file:" + externalFile
                )) {
            var sources = ctx.getBean(AppProperties.class).sources();
            assertThat(sources).hasSize(2);
            assertThat(sources.get(0).resolvedBaseUrls())
                    .containsExactly("http://vmalert-1:9093", "http://vmalert-2:9093");
            assertThat(sources.get(1).resolvedBaseUrls())
                    .containsExactly("http://vmalert-primary:9093", "http://vmalert-secondary:9093");
        }
    }

    @Test
    void rejectsSourceWithoutBaseUrlOrBaseUrls() throws Exception {
        Path externalFile = tempDir.resolve("sources-invalid.yml");
        Files.writeString(externalFile, """
                app:
                  sources:
                    - id: broken-vm
                      name: "Broken VM"
                      active: true
                      enabled: true
                """);

        assertThatThrownBy(() -> new SpringApplicationBuilder(AlertViewerApplication.class)
                .web(WebApplicationType.NONE)
                .run(
                        "--app.storage.mode=memory",
                        "--app.poller.initial-sync-on-startup=false",
                        "--spring.config.additional-location=optional:file:" + externalFile
                ))
                .hasRootCauseInstanceOf(BindValidationException.class);
    }
}

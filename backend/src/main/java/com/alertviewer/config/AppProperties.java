package com.alertviewer.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;

@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        @Valid @NotNull PollerProperties poller,
        @Valid @NotNull RetentionProperties retention,
        @Valid List<AlertSourceProperties> sources
) {
    public AppProperties {
        sources = sources == null ? List.of() : List.copyOf(sources);
    }

    public record PollerProperties(
            @NotNull Duration interval,
            @NotNull Duration timeout,
            boolean initialSyncOnStartup
    ) {
        public PollerProperties {
            if (interval == null) {
                interval = Duration.ofSeconds(30);
            }
            if (timeout == null) {
                timeout = Duration.ofSeconds(10);
            }
        }
    }

    public record RetentionProperties(
            boolean enabled,
            @NotNull Duration archiveTtl,
            @NotBlank String cleanupCron
    ) {
        public RetentionProperties {
            if (archiveTtl == null) {
                archiveTtl = Duration.ofDays(90);
            }
            if (cleanupCron == null || cleanupCron.isBlank()) {
                cleanupCron = "0 0 * * * *";
            }
        }
    }

    public record AlertSourceProperties(
            @NotBlank String id,
            @NotBlank String name,
            @NotBlank String baseUrl,
            boolean active,
            boolean silenced,
            boolean inhibited,
            boolean unprocessed,
            List<String> filters,
            boolean enabled
    ) {
        public AlertSourceProperties {
            filters = filters == null ? List.of() : List.copyOf(filters);
        }
    }
}

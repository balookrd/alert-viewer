package com.alertviewer.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        @Valid @NotNull PollerProperties poller,
        @Valid @NotNull RetentionProperties retention,
        InstanceColumnProperties instanceColumn,
        @Valid List<AlertSourceProperties> sources
) {
    public AppProperties {
        sources = sources == null ? List.of() : List.copyOf(sources);
    }

    public record InstanceColumnProperties(
            String title,
            List<String> primary,
            List<String> secondary
    ) {
        public InstanceColumnProperties {
            primary = primary == null ? null : List.copyOf(primary);
            secondary = secondary == null ? null : List.copyOf(secondary);
        }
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
            String baseUrl,
            List<String> baseUrls,
            boolean active,
            boolean silenced,
            boolean inhibited,
            boolean unprocessed,
            List<String> filters,
            boolean enabled,
            InstanceColumnProperties instanceColumn
    ) {
        public AlertSourceProperties {
            baseUrls = baseUrls == null ? List.of() : List.copyOf(baseUrls);
            filters = filters == null ? List.of() : List.copyOf(filters);
        }

        public List<String> resolvedBaseUrls() {
            Set<String> normalized = new LinkedHashSet<>();
            addNormalizedUrl(normalized, baseUrl);
            for (String url : baseUrls) {
                addNormalizedUrl(normalized, url);
            }
            return List.copyOf(normalized);
        }

        @AssertTrue(message = "At least one non-blank base-url or base-urls entry must be configured")
        public boolean isBaseUrlConfigured() {
            return !resolvedBaseUrls().isEmpty();
        }

        private static void addNormalizedUrl(Set<String> target, String raw) {
            if (raw == null) {
                return;
            }
            String trimmed = raw.trim();
            while (trimmed.endsWith("/")) {
                trimmed = trimmed.substring(0, trimmed.length() - 1);
            }
            if (!trimmed.isEmpty()) {
                target.add(trimmed);
            }
        }
    }
}

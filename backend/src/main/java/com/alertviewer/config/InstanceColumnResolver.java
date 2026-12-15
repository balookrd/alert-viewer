package com.alertviewer.config;

import com.alertviewer.domain.AlertRecord;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class InstanceColumnResolver {

    public static final String DEFAULT_TITLE = "Instance / Env";
    public static final List<String> DEFAULT_PRIMARY = List.of("instance");
    public static final List<String> DEFAULT_SECONDARY = List.of("env");

    private static final String LABELS_PREFIX = "labels.";
    private static final String ANNOTATIONS_PREFIX = "annotations.";

    private final EffectiveConfig globalConfig;
    private final Map<String, EffectiveConfig> perSourceConfigs;
    private final Map<String, String> sourceNames;

    public InstanceColumnResolver(AppProperties properties) {
        EffectiveConfig builtIn = new EffectiveConfig(DEFAULT_TITLE, DEFAULT_PRIMARY, DEFAULT_SECONDARY);
        AppProperties.InstanceColumnProperties globalProps = properties == null ? null : properties.instanceColumn();
        this.globalConfig = merge(builtIn, globalProps);

        Map<String, EffectiveConfig> configs = new HashMap<>();
        Map<String, String> names = new HashMap<>();
        if (properties != null && properties.sources() != null) {
            for (var source : properties.sources()) {
                configs.put(source.id(), merge(this.globalConfig, source.instanceColumn()));
                if (source.name() != null && !source.name().isBlank()) {
                    names.put(source.id(), source.name().trim());
                }
            }
        }
        this.perSourceConfigs = Map.copyOf(configs);
        this.sourceNames = Map.copyOf(names);
    }

    public static InstanceColumnResolver defaults() {
        return new InstanceColumnResolver(null);
    }

    public String globalTitle() {
        return globalConfig.title();
    }

    public String titleForSource(String sourceId) {
        return configFor(sourceId).title();
    }

    public String resolvePrimary(AlertRecord record) {
        if (record == null) {
            return null;
        }
        return resolveFirst(
                configFor(record.sourceId()).primary(),
                record.sourceId(),
                record.labels(),
                record.annotations(),
                record.alertName(),
                record.severity(),
                record.alertGroup(),
                record.env()
        );
    }

    public String resolveSecondary(AlertRecord record) {
        if (record == null) {
            return null;
        }
        return resolveFirst(
                configFor(record.sourceId()).secondary(),
                record.sourceId(),
                record.labels(),
                record.annotations(),
                record.alertName(),
                record.severity(),
                record.alertGroup(),
                record.env()
        );
    }

    public String resolveSecondary(
            String sourceId,
            Map<String, String> labels,
            Map<String, String> annotations,
            String alertName,
            String severity,
            String alertGroup
    ) {
        return resolveFirst(
                configFor(sourceId).secondary(),
                sourceId,
                labels,
                annotations,
                alertName,
                severity,
                alertGroup,
                null
        );
    }

    private EffectiveConfig configFor(String sourceId) {
        if (sourceId == null) {
            return globalConfig;
        }
        return perSourceConfigs.getOrDefault(sourceId, globalConfig);
    }

    private String resolveFirst(
            List<String> keys,
            String sourceId,
            Map<String, String> labels,
            Map<String, String> annotations,
            String alertName,
            String severity,
            String alertGroup,
            String storedEnv
    ) {
        if (keys == null || keys.isEmpty()) {
            return null;
        }
        Map<String, String> safeLabels = labels == null ? Map.of() : labels;
        Map<String, String> safeAnnotations = annotations == null ? Map.of() : annotations;

        for (String key : keys) {
            String resolved = resolveKey(key, sourceId, safeLabels, safeAnnotations, alertName, severity, alertGroup, storedEnv);
            if (resolved != null && !resolved.isBlank()) {
                return resolved.trim();
            }
        }
        return null;
    }

    private String resolveKey(
            String key,
            String sourceId,
            Map<String, String> labels,
            Map<String, String> annotations,
            String alertName,
            String severity,
            String alertGroup,
            String storedEnv
    ) {
        if (key == null || key.isBlank()) {
            return null;
        }
        if (key.startsWith(LABELS_PREFIX)) {
            String labelKey = key.substring(LABELS_PREFIX.length());
            return labelKey.isEmpty() ? null : labels.get(labelKey);
        }
        if (key.startsWith(ANNOTATIONS_PREFIX)) {
            String annKey = key.substring(ANNOTATIONS_PREFIX.length());
            return annKey.isEmpty() ? null : annotations.get(annKey);
        }
        return switch (key) {
            case "sourceName" -> sourceId == null ? null : sourceNames.getOrDefault(sourceId, sourceId);
            case "sourceId" -> sourceId;
            case "alertGroup" -> firstNonBlank(alertGroup, labels.get("alertgroup"));
            case "severity" -> severity;
            case "alertName" -> alertName;
            case "env" -> firstNonBlank(labels.get("env"), storedEnv);
            default -> labels.get(key);
        };
    }

    private static EffectiveConfig merge(EffectiveConfig base, AppProperties.InstanceColumnProperties override) {
        if (override == null) {
            return base;
        }
        String title = (override.title() != null && !override.title().isBlank())
                ? override.title().trim()
                : base.title();
        List<String> primary = override.primary() != null
                ? normalizeKeys(override.primary())
                : base.primary();
        List<String> secondary = override.secondary() != null
                ? normalizeKeys(override.secondary())
                : base.secondary();
        return new EffectiveConfig(title, primary, secondary);
    }

    private static List<String> normalizeKeys(List<String> raw) {
        return raw.stream()
                .filter(k -> k != null && !k.isBlank())
                .map(String::trim)
                .toList();
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first.trim();
        }
        if (second != null && !second.isBlank()) {
            return second.trim();
        }
        return null;
    }

    private record EffectiveConfig(
            String title,
            List<String> primary,
            List<String> secondary
    ) {
    }
}

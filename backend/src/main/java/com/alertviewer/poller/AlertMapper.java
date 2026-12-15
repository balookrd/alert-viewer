package com.alertviewer.poller;

import com.alertviewer.config.InstanceColumnResolver;
import com.alertviewer.domain.AlertRecord;
import com.alertviewer.domain.AlertState;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

@Component
public class AlertMapper {

    private static final Instant ZERO_THRESHOLD = Instant.parse("1970-01-02T00:00:00Z");

    private final InstanceColumnResolver instanceColumnResolver;

    public AlertMapper() {
        this(InstanceColumnResolver.defaults());
    }

    @Autowired
    public AlertMapper(InstanceColumnResolver instanceColumnResolver) {
        this.instanceColumnResolver = instanceColumnResolver == null
                ? InstanceColumnResolver.defaults()
                : instanceColumnResolver;
    }

    public AlertRecord toDomain(String sourceId, AlertmanagerAlertDto dto, Instant syncTime) {
        Map<String, String> labels = dto.labels() == null ? Map.of() : Map.copyOf(dto.labels());
        Map<String, String> annotations = dto.annotations() == null ? Map.of() : Map.copyOf(dto.annotations());

        String fingerprint = (dto.fingerprint() != null && !dto.fingerprint().isBlank())
                ? dto.fingerprint().trim()
                : computeFingerprint(labels);

        String alertName = firstNonBlank(labels.get("alertname"), "unknown");
        String severity = firstNonBlank(labels.get("severity"), annotations.get("severity"), "unknown")
                .toLowerCase(Locale.ROOT);
        String alertGroup = blankToNull(labels.get("alertgroup"));
        String env = instanceColumnResolver.resolveSecondary(
                sourceId,
                labels,
                annotations,
                alertName,
                severity,
                alertGroup
        );

        AlertState state = resolveState(dto.status());
        List<String> silencedBy = dto.status() != null && dto.status().silencedBy() != null
                ? List.copyOf(dto.status().silencedBy())
                : List.of();
        List<String> inhibitedBy = dto.status() != null && dto.status().inhibitedBy() != null
                ? List.copyOf(dto.status().inhibitedBy())
                : List.of();

        Instant startsAt = parseInstantOrDefault(dto.startsAt(), syncTime);
        Instant endsAt = parseInstantOrNull(dto.endsAt());
        Instant sourceUpdatedAt = parseInstantOrNull(dto.updatedAt());

        return new AlertRecord(
                null,
                sourceId,
                fingerprint,
                alertName,
                severity,
                env,
                alertGroup,
                state,
                silencedBy,
                inhibitedBy,
                labels,
                annotations,
                blankToNull(dto.generatorURL()),
                startsAt,
                endsAt,
                sourceUpdatedAt,
                syncTime,
                null
        );
    }

    static String computeFingerprint(Map<String, String> labels) {
        TreeMap<String, String> sorted = new TreeMap<>(labels);
        StringBuilder sb = new StringBuilder();
        for (var entry : sorted.entrySet()) {
            sb.append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private static AlertState resolveState(AlertmanagerAlertDto.StatusDto status) {
        if (status != null && status.state() != null && "suppressed".equalsIgnoreCase(status.state().trim())) {
            return AlertState.SUPPRESSED;
        }
        return AlertState.ACTIVE;
    }

    private static Instant parseInstantOrDefault(String raw, Instant fallback) {
        Instant parsed = parseInstantOrNull(raw);
        return parsed != null ? parsed : fallback;
    }

    static Instant parseInstantOrNull(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            Instant instant = OffsetDateTime.parse(raw.trim()).toInstant();
            if (instant.isBefore(ZERO_THRESHOLD)) {
                return null;
            }
            return instant;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate.trim();
            }
        }
        return "";
    }

    private static String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}

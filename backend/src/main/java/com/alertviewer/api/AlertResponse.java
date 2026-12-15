package com.alertviewer.api;

import com.alertviewer.config.InstanceColumnResolver;
import com.alertviewer.domain.AlertRecord;
import com.alertviewer.domain.AlertState;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record AlertResponse(
        Long id,
        String sourceId,
        String fingerprint,
        String alertName,
        String severity,
        String env,
        String alertGroup,
        AlertState state,
        List<String> silencedBy,
        List<String> inhibitedBy,
        Map<String, String> labels,
        Map<String, String> annotations,
        String generatorUrl,
        Instant startsAt,
        Instant endsAt,
        Instant sourceUpdatedAt,
        Instant lastSeenAt,
        Instant resolvedAt,
        String displayPrimary,
        String displaySecondary
) {
    public static AlertResponse from(AlertRecord record, InstanceColumnResolver resolver) {
        return new AlertResponse(
                record.id(),
                record.sourceId(),
                record.fingerprint(),
                record.alertName(),
                record.severity(),
                record.env(),
                record.alertGroup(),
                record.state(),
                record.silencedBy(),
                record.inhibitedBy(),
                record.labels(),
                record.annotations(),
                record.generatorUrl(),
                record.startsAt(),
                record.endsAt(),
                record.sourceUpdatedAt(),
                record.lastSeenAt(),
                record.resolvedAt(),
                resolver.resolvePrimary(record),
                resolver.resolveSecondary(record)
        );
    }
}

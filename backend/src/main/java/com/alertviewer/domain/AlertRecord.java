package com.alertviewer.domain;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record AlertRecord(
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
        Instant resolvedAt
) {
}

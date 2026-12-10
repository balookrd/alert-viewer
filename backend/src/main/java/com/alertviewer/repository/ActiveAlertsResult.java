package com.alertviewer.repository;

import com.alertviewer.domain.AlertRecord;

import java.util.Map;

public record ActiveAlertsResult(
        java.util.List<AlertRecord> items,
        Map<String, Long> countsBySeverity,
        Map<String, Long> countsByState,
        long total
) {
}

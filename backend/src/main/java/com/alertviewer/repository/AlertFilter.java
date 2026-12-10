package com.alertviewer.repository;

import com.alertviewer.domain.AlertState;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record AlertFilter(
        String sourceId,
        List<AlertState> states,
        List<String> severities,
        String env,
        String query,
        Map<String, String> labels,
        Instant from,
        Instant to,
        String sort
) {
    public AlertFilter {
        states = states == null ? List.of() : List.copyOf(states);
        severities = severities == null ? List.of() : List.copyOf(severities);
        labels = labels == null ? Map.of() : Map.copyOf(labels);
    }
}

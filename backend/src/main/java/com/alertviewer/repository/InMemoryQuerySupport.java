package com.alertviewer.repository;

import com.alertviewer.domain.AlertRecord;

import java.util.Comparator;
import java.util.Locale;
import java.util.Map;

final class InMemoryQuerySupport {

    private static final Map<String, Integer> SEVERITY_PRIORITY = Map.of(
            "critical", 1,
            "warning", 2,
            "info", 3
    );

    private InMemoryQuerySupport() {
    }

    static boolean accept(AlertRecord rec, AlertFilter flt) {
        if (flt.sourceId() != null && !flt.sourceId().isBlank() && !flt.sourceId().trim().equals(rec.sourceId())) {
            return false;
        }
        if (!flt.states().isEmpty() && !flt.states().contains(rec.state())) {
            return false;
        }
        if (!flt.severities().isEmpty() && flt.severities().stream().noneMatch(s -> s.equalsIgnoreCase(rec.severity()))) {
            return false;
        }
        if (flt.env() != null && !flt.env().isBlank() && !flt.env().trim().equals(rec.env())) {
            return false;
        }
        if (flt.from() != null && (rec.startsAt() == null || rec.startsAt().isBefore(flt.from()))) {
            return false;
        }
        if (flt.to() != null && (rec.startsAt() == null || rec.startsAt().isAfter(flt.to()))) {
            return false;
        }
        if (flt.query() != null && !flt.query().isBlank() && !matchesText(rec, flt.query().trim().toLowerCase(Locale.ROOT))) {
            return false;
        }
        for (var kv : flt.labels().entrySet()) {
            if (!kv.getValue().equals(rec.labels().get(kv.getKey()))) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesText(AlertRecord rec, String q) {
        for (String token : q.split("\\s+")) {
            if (!matchesToken(rec, token)) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesToken(AlertRecord rec, String token) {
        if (containsIgnoreCase(rec.alertName(), token)
                || containsIgnoreCase(rec.env(), token)
                || containsIgnoreCase(rec.alertGroup(), token)) {
            return true;
        }
        return rec.labels().entrySet().stream()
                .anyMatch(e -> containsIgnoreCase(e.getKey(), token) || containsIgnoreCase(e.getValue(), token))
                || rec.annotations().entrySet().stream()
                .anyMatch(e -> containsIgnoreCase(e.getKey(), token) || containsIgnoreCase(e.getValue(), token));
    }

    private static boolean containsIgnoreCase(String value, String needleLower) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needleLower);
    }

    static Comparator<AlertRecord> sortOrder(String sort) {
        if ("starts_at_desc".equalsIgnoreCase(sort)) {
            return Comparator.comparing(AlertRecord::startsAt, Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(AlertRecord::id, Comparator.nullsLast(Comparator.reverseOrder()));
        }
        if ("starts_at_asc".equalsIgnoreCase(sort)) {
            return Comparator.comparing(AlertRecord::startsAt, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(AlertRecord::id, Comparator.nullsLast(Comparator.naturalOrder()));
        }
        return Comparator.comparingInt(InMemoryQuerySupport::severityRank)
                .thenComparing(AlertRecord::startsAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(AlertRecord::id, Comparator.nullsLast(Comparator.reverseOrder()));
    }

    private static int severityRank(AlertRecord record) {
        if (record.severity() == null) {
            return 4;
        }
        return SEVERITY_PRIORITY.getOrDefault(record.severity().toLowerCase(Locale.ROOT), 4);
    }
}

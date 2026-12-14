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
        if (flt.query() != null && !flt.query().isBlank() && !matchesText(rec, flt.query())) {
            return false;
        }
        for (var kv : flt.labels().entrySet()) {
            if (!kv.getValue().equals(rec.labels().get(kv.getKey()))) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesText(AlertRecord rec, String query) {
        for (SearchQueryParser.SearchToken token : SearchQueryParser.parse(query)) {
            String needleLower = token.value().toLowerCase(Locale.ROOT);
            if (token.scope() == SearchQueryParser.Scope.HOST) {
                if (!matchesHost(rec, needleLower)) {
                    return false;
                }
            } else if (!matchesVisibleFields(rec, needleLower)) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesVisibleFields(AlertRecord rec, String needleLower) {
        return containsIgnoreCase(rec.alertName(), needleLower)
                || containsIgnoreCase(rec.env(), needleLower)
                || containsIgnoreCase(rec.annotations().get("summary"), needleLower)
                || matchesHost(rec, needleLower);
    }

    private static boolean matchesHost(AlertRecord rec, String needleLower) {
        for (String key : SearchQueryParser.HOST_LABEL_KEYS) {
            if (containsIgnoreCase(rec.labels().get(key), needleLower)) {
                return true;
            }
        }
        return false;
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

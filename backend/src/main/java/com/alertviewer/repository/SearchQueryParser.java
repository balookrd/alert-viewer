package com.alertviewer.repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class SearchQueryParser {

    static final List<String> HOST_LABEL_KEYS = List.of("instance", "host", "hostname", "nodename", "node");

    enum Scope {
        ANY,
        HOST
    }

    record SearchToken(Scope scope, String value) {
    }

    private SearchQueryParser() {
    }

    static List<SearchToken> parse(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        String[] parts = query.trim().split("\\s+");
        List<SearchToken> tokens = new ArrayList<>(parts.length);
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            String lower = part.toLowerCase(Locale.ROOT);
            if (lower.startsWith("host:")) {
                String value = part.substring("host:".length());
                if (!value.isEmpty()) {
                    tokens.add(new SearchToken(Scope.HOST, value));
                }
            } else if (lower.startsWith("instance:")) {
                String value = part.substring("instance:".length());
                if (!value.isEmpty()) {
                    tokens.add(new SearchToken(Scope.HOST, value));
                }
            } else {
                tokens.add(new SearchToken(Scope.ANY, part));
            }
        }
        return tokens;
    }
}

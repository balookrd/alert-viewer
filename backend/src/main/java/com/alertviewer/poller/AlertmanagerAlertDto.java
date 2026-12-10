package com.alertviewer.poller;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AlertmanagerAlertDto(
        String fingerprint,
        Map<String, String> labels,
        Map<String, String> annotations,
        String startsAt,
        String endsAt,
        String updatedAt,
        String generatorURL,
        StatusDto status
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record StatusDto(
            String state,
            List<String> silencedBy,
            List<String> inhibitedBy
    ) {
    }
}

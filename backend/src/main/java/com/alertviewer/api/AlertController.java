package com.alertviewer.api;

import com.alertviewer.config.InstanceColumnResolver;
import com.alertviewer.domain.AlertState;
import com.alertviewer.repository.ActiveAlertsResult;
import com.alertviewer.repository.AlertFilter;
import com.alertviewer.repository.AlertPage;
import com.alertviewer.repository.AlertStorage;
import com.alertviewer.sse.AlertSseBroadcaster;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/alerts")
public class AlertController {

    private final AlertStorage alertStorage;
    private final AlertSseBroadcaster sseBroadcaster;
    private final InstanceColumnResolver instanceColumnResolver;

    public AlertController(
            AlertStorage alertStorage,
            AlertSseBroadcaster sseBroadcaster,
            InstanceColumnResolver instanceColumnResolver
    ) {
        this.alertStorage = alertStorage;
        this.sseBroadcaster = sseBroadcaster;
        this.instanceColumnResolver = instanceColumnResolver;
    }

    @GetMapping("/active")
    public ActiveAlertsResponse getActive(
            @RequestParam(required = false) String sourceId,
            @RequestParam(required = false) List<String> state,
            @RequestParam(required = false) List<String> severity,
            @RequestParam(required = false) String env,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) List<String> label,
            @RequestParam(defaultValue = "severity_desc") String sort
    ) {
        List<AlertState> states = parseStates(state, List.of(AlertState.ACTIVE, AlertState.SUPPRESSED));
        AlertFilter filter = new AlertFilter(
                sourceId,
                states,
                severity,
                env,
                q,
                parseLabels(label),
                null,
                null,
                sort
        );
        ActiveAlertsResult result = alertStorage.queryActive(filter);
        List<AlertResponse> items = result.items().stream()
                .map(record -> AlertResponse.from(record, instanceColumnResolver))
                .toList();
        return new ActiveAlertsResponse(
                items,
                result.countsBySeverity(),
                result.countsByState(),
                result.total()
        );
    }

    @GetMapping("/archive")
    public AlertPageResponse getArchive(
            @RequestParam(required = false) String sourceId,
            @RequestParam(required = false) List<String> state,
            @RequestParam(required = false) List<String> severity,
            @RequestParam(required = false) String env,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) List<String> label,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size
    ) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("'from' must not be after 'to'");
        }
        List<AlertState> states = parseStates(state, List.of(AlertState.RESOLVED));
        AlertFilter filter = new AlertFilter(
                sourceId,
                states,
                severity,
                env,
                q,
                parseLabels(label),
                from,
                to,
                null
        );
        AlertPage result = alertStorage.queryArchive(filter, page, size);
        List<AlertResponse> items = result.items().stream()
                .map(record -> AlertResponse.from(record, instanceColumnResolver))
                .toList();
        return new AlertPageResponse(
                items,
                result.page(),
                result.size(),
                result.totalElements(),
                result.totalPages()
        );
    }

    @GetMapping("/{id}")
    public AlertResponse getById(@PathVariable long id) {
        return alertStorage.loadById(id)
                .map(record -> AlertResponse.from(record, instanceColumnResolver))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Alert not found: " + id));
    }

    public record ActiveAlertsResponse(
            List<AlertResponse> items,
            Map<String, Long> countsBySeverity,
            Map<String, Long> countsByState,
            long total
    ) {
    }

    public record AlertPageResponse(
            List<AlertResponse> items,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() {
        return sseBroadcaster.register();
    }

    private static List<AlertState> parseStates(List<String> rawStates, List<AlertState> defaults) {
        if (rawStates == null || rawStates.isEmpty()) {
            return defaults;
        }
        return rawStates.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(s -> {
                    try {
                        return AlertState.valueOf(s.trim().toUpperCase(Locale.ROOT));
                    } catch (IllegalArgumentException e) {
                        throw new IllegalArgumentException("Invalid alert state: " + s);
                    }
                })
                .toList();
    }

    private static Map<String, String> parseLabels(List<String> rawLabels) {
        if (rawLabels == null || rawLabels.isEmpty()) {
            return Map.of();
        }
        Map<String, String> parsed = new LinkedHashMap<>();
        for (String item : rawLabels) {
            if (item == null || item.isBlank()) {
                continue;
            }
            int eq = item.indexOf('=');
            int colon = item.indexOf(':');
            int sep = (eq >= 0 && (colon < 0 || eq < colon)) ? eq : colon;
            if (sep <= 0 || sep == item.length() - 1) {
                throw new IllegalArgumentException("Invalid label filter (expected key=value or key:value): " + item);
            }
            parsed.put(item.substring(0, sep).trim(), item.substring(sep + 1).trim());
        }
        return parsed;
    }
}

package com.alertviewer.poller;

import com.alertviewer.config.AppProperties;
import com.alertviewer.config.InstanceColumnResolver;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class SourceStatusRegistry {

    private final AppProperties properties;
    private final Map<String, SourceStatus> statuses = new ConcurrentHashMap<>();

    public SourceStatusRegistry(AppProperties properties, InstanceColumnResolver instanceColumnResolver) {
        this.properties = properties;
        for (var source : properties.sources()) {
            List<String> resolvedUrls = source.resolvedBaseUrls();
            String primaryUrl = resolvedUrls.isEmpty() ? source.baseUrl() : resolvedUrls.getFirst();
            statuses.put(source.id(), new SourceStatus(
                    source.id(),
                    source.name(),
                    primaryUrl,
                    resolvedUrls,
                    source.enabled(),
                    source.filters(),
                    source.enabled() ? SourceStatus.SyncState.PENDING : SourceStatus.SyncState.DISABLED,
                    null,
                    null,
                    null,
                    null,
                    instanceColumnResolver.titleForSource(source.id())
            ));
        }
    }

    public void recordSuccess(String sourceId, String activeBaseUrl, Instant syncTime, int alertCount) {
        statuses.computeIfPresent(sourceId, (id, current) -> new SourceStatus(
                current.id(),
                current.name(),
                activeBaseUrl != null ? activeBaseUrl : current.baseUrl(),
                current.baseUrls(),
                current.enabled(),
                current.filters(),
                SourceStatus.SyncState.OK,
                syncTime,
                syncTime,
                alertCount,
                null,
                current.instanceColumnTitle()
        ));
    }

    public void recordError(String sourceId, Instant syncTime, String error) {
        statuses.computeIfPresent(sourceId, (id, current) -> new SourceStatus(
                current.id(),
                current.name(),
                current.baseUrl(),
                current.baseUrls(),
                current.enabled(),
                current.filters(),
                SourceStatus.SyncState.ERROR,
                syncTime,
                current.lastSuccessAt(),
                current.lastAlertCount(),
                error,
                current.instanceColumnTitle()
        ));
    }

    public List<SourceStatus> getAll() {
        return properties.sources().stream()
                .map(s -> statuses.get(s.id()))
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    public Optional<SourceStatus> getById(String sourceId) {
        return Optional.ofNullable(statuses.get(sourceId));
    }
}

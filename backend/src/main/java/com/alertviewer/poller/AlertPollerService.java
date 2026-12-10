package com.alertviewer.poller;

import com.alertviewer.config.AppProperties;
import com.alertviewer.domain.AlertRecord;
import com.alertviewer.sse.AlertSseBroadcaster;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class AlertPollerService {

    private static final Logger log = LoggerFactory.getLogger(AlertPollerService.class);
    private static final ParameterizedTypeReference<List<AlertmanagerAlertDto>> ALERT_LIST_TYPE =
            new ParameterizedTypeReference<>() {};

    private final AppProperties properties;
    private final AlertMapper alertMapper;
    private final AlertReconciliationService reconciliationService;
    private final SourceStatusRegistry statusRegistry;
    private final AlertSseBroadcaster sseBroadcaster;
    private final RestClient restClient;

    public AlertPollerService(
            AppProperties properties,
            AlertMapper alertMapper,
            AlertReconciliationService reconciliationService,
            SourceStatusRegistry statusRegistry,
            AlertSseBroadcaster sseBroadcaster
    ) {
        this.properties = properties;
        this.alertMapper = alertMapper;
        this.reconciliationService = reconciliationService;
        this.statusRegistry = statusRegistry;
        this.sseBroadcaster = sseBroadcaster;

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        int timeoutMs = (int) Math.max(1000, properties.poller().timeout().toMillis());
        requestFactory.setConnectTimeout(timeoutMs);
        requestFactory.setReadTimeout(timeoutMs);
        this.restClient = RestClient.builder().requestFactory(requestFactory).build();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (properties.poller().initialSyncOnStartup()) {
            syncAll();
        }
    }

    @Scheduled(fixedDelayString = "${app.poller.interval:PT30S}", initialDelayString = "${app.poller.interval:PT30S}")
    public void scheduledSync() {
        syncAll();
    }

    public void syncAll() {
        for (var source : properties.sources()) {
            if (source.enabled()) {
                syncSourceInternal(source);
            }
        }
    }

    public Optional<SourceStatus> syncSource(String sourceId) {
        return properties.sources().stream()
                .filter(s -> s.id().equals(sourceId))
                .findFirst()
                .map(source -> {
                    if (source.enabled()) {
                        syncSourceInternal(source);
                    }
                    return statusRegistry.getById(sourceId).orElseThrow();
                });
    }

    private void syncSourceInternal(AppProperties.AlertSourceProperties source) {
        Instant syncTime = Instant.now();
        try {
            URI uri = buildAlertsUri(source);
            List<AlertmanagerAlertDto> dtos = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(ALERT_LIST_TYPE);

            List<AlertmanagerAlertDto> safeDtos = dtos == null ? List.of() : dtos;
            List<AlertRecord> snapshot = safeDtos.stream()
                    .map(dto -> alertMapper.toDomain(source.id(), dto, syncTime))
                    .toList();

            var outcome = reconciliationService.reconcile(source.id(), snapshot, syncTime);
            statusRegistry.recordSuccess(source.id(), syncTime, snapshot.size());
            sseBroadcaster.broadcastSyncCompleted(
                    source.id(),
                    outcome.upsertedCount(),
                    outcome.resolvedCount(),
                    SourceStatus.SyncState.OK.name()
            );
            log.debug("Synced source {}: {} upserted, {} resolved",
                    source.id(), outcome.upsertedCount(), outcome.resolvedCount());
        } catch (Exception ex) {
            String message = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            statusRegistry.recordError(source.id(), syncTime, message);
            sseBroadcaster.broadcastSyncCompleted(source.id(), 0, 0, SourceStatus.SyncState.ERROR.name());
            log.warn("Failed to sync source {}: {}", source.id(), message);
        }
    }

    static URI buildAlertsUri(AppProperties.AlertSourceProperties source) {
        String base = source.baseUrl().endsWith("/")
                ? source.baseUrl().substring(0, source.baseUrl().length() - 1)
                : source.baseUrl();

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(base + "/api/v2/alerts")
                .queryParam("active", source.active())
                .queryParam("silenced", source.silenced())
                .queryParam("inhibited", source.inhibited())
                .queryParam("unprocessed", source.unprocessed());

        for (String filter : source.filters()) {
            if (filter != null && !filter.isBlank()) {
                builder.queryParam("filter", filter);
            }
        }
        return builder.build().encode().toUri();
    }
}

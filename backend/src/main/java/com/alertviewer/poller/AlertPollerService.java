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
import java.util.ArrayList;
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
    private final FailoverHostSelector hostSelector;
    private final RestClient restClient;

    public AlertPollerService(
            AppProperties properties,
            AlertMapper alertMapper,
            AlertReconciliationService reconciliationService,
            SourceStatusRegistry statusRegistry,
            AlertSseBroadcaster sseBroadcaster,
            FailoverHostSelector hostSelector
    ) {
        this.properties = properties;
        this.alertMapper = alertMapper;
        this.reconciliationService = reconciliationService;
        this.statusRegistry = statusRegistry;
        this.sseBroadcaster = sseBroadcaster;
        this.hostSelector = hostSelector;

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
        List<String> pool = source.resolvedBaseUrls();
        List<String> orderedHosts = hostSelector.orderedHosts(pool);
        List<String> errors = new ArrayList<>(orderedHosts.size());

        for (String host : orderedHosts) {
            try {
                URI uri = buildAlertsUri(host, source);
                List<AlertmanagerAlertDto> dtos = restClient.get()
                        .uri(uri)
                        .retrieve()
                        .body(ALERT_LIST_TYPE);

                List<AlertmanagerAlertDto> safeDtos = dtos == null ? List.of() : dtos;
                List<AlertRecord> snapshot = safeDtos.stream()
                        .map(dto -> alertMapper.toDomain(source.id(), dto, syncTime))
                        .toList();

                hostSelector.markSuccess(pool, host);
                var outcome = reconciliationService.reconcile(source.id(), snapshot, syncTime);
                statusRegistry.recordSuccess(source.id(), host, syncTime, snapshot.size());
                sseBroadcaster.broadcastSyncCompleted(
                        source.id(),
                        outcome.upsertedCount(),
                        outcome.resolvedCount(),
                        SourceStatus.SyncState.OK.name()
                );
                log.debug("Synced source {} via {}: {} upserted, {} resolved",
                        source.id(), host, outcome.upsertedCount(), outcome.resolvedCount());
                return;
            } catch (Exception ex) {
                String message = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
                errors.add(host + ": " + message);
                log.warn("Failed to sync source {} from host {}: {}", source.id(), host, message);
            }
        }

        String aggregatedError = errors.isEmpty() ? "No base URLs configured" : String.join("; ", errors);
        statusRegistry.recordError(source.id(), syncTime, aggregatedError);
        sseBroadcaster.broadcastSyncCompleted(source.id(), 0, 0, SourceStatus.SyncState.ERROR.name());
    }

    static URI buildAlertsUri(String baseUrl, AppProperties.AlertSourceProperties source) {
        String base = baseUrl.endsWith("/")
                ? baseUrl.substring(0, baseUrl.length() - 1)
                : baseUrl;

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

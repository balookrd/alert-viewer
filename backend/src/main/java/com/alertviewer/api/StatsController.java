package com.alertviewer.api;

import com.alertviewer.config.InstanceColumnResolver;
import com.alertviewer.poller.SourceStatus;
import com.alertviewer.poller.SourceStatusRegistry;
import com.alertviewer.repository.AlertFilter;
import com.alertviewer.repository.AlertStorage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/stats")
public class StatsController {

    private final AlertStorage alertStorage;
    private final SourceStatusRegistry statusRegistry;
    private final InstanceColumnResolver instanceColumnResolver;
    private final boolean historyEnabled;

    public StatsController(
            AlertStorage alertStorage,
            SourceStatusRegistry statusRegistry,
            InstanceColumnResolver instanceColumnResolver,
            @Value("${app.storage.mode:postgres}") String storageMode
    ) {
        this.alertStorage = alertStorage;
        this.statusRegistry = statusRegistry;
        this.instanceColumnResolver = instanceColumnResolver;
        this.historyEnabled = !"memory".equalsIgnoreCase(storageMode);
    }

    @GetMapping
    public StatsResponse stats() {
        var activeResult = alertStorage.queryActive(new AlertFilter(null, null, null, null, null, null, null, null, null));
        long activeCount = activeResult.countsByState().getOrDefault("ACTIVE", 0L);
        long suppressedCount = activeResult.countsByState().getOrDefault("SUPPRESSED", 0L);
        long archiveTotal = historyEnabled ? alertStorage.countArchived() : 0L;
        List<String> envs = alertStorage.listEnvironments();
        List<SourceStatus> sources = statusRegistry.getAll();

        return new StatsResponse(
                historyEnabled,
                activeCount,
                suppressedCount,
                activeResult.total(),
                archiveTotal,
                activeResult.countsBySeverity(),
                envs,
                sources,
                instanceColumnResolver.globalTitle()
        );
    }

    public record StatsResponse(
            boolean historyEnabled,
            long activeTotal,
            long suppressedTotal,
            long openTotal,
            long archiveTotal,
            Map<String, Long> openBySeverity,
            List<String> envs,
            List<SourceStatus> sources,
            String instanceColumnTitle
    ) {
    }
}

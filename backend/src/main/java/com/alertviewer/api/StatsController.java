package com.alertviewer.api;

import com.alertviewer.poller.SourceStatus;
import com.alertviewer.poller.SourceStatusRegistry;
import com.alertviewer.repository.AlertFilter;
import com.alertviewer.repository.AlertRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/stats")
public class StatsController {

    private final AlertRepository alertRepository;
    private final SourceStatusRegistry statusRegistry;

    public StatsController(AlertRepository alertRepository, SourceStatusRegistry statusRegistry) {
        this.alertRepository = alertRepository;
        this.statusRegistry = statusRegistry;
    }

    @GetMapping
    public StatsResponse stats() {
        var activeResult = alertRepository.findActive(new AlertFilter(null, null, null, null, null, null, null, null, null));
        long activeCount = activeResult.countsByState().getOrDefault("ACTIVE", 0L);
        long suppressedCount = activeResult.countsByState().getOrDefault("SUPPRESSED", 0L);
        long archiveTotal = alertRepository.countAll();
        List<String> envs = alertRepository.findDistinctEnvs();
        List<SourceStatus> sources = statusRegistry.getAll();

        return new StatsResponse(
                activeCount,
                suppressedCount,
                activeResult.total(),
                archiveTotal,
                activeResult.countsBySeverity(),
                envs,
                sources
        );
    }

    public record StatsResponse(
            long activeTotal,
            long suppressedTotal,
            long openTotal,
            long archiveTotal,
            Map<String, Long> openBySeverity,
            List<String> envs,
            List<SourceStatus> sources
    ) {
    }
}

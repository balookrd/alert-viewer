package com.alertviewer.retention;

import com.alertviewer.config.AppProperties;
import com.alertviewer.repository.AlertRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class ArchiveRetentionJob {

    private static final Logger log = LoggerFactory.getLogger(ArchiveRetentionJob.class);

    private final AppProperties properties;
    private final AlertRepository alertRepository;

    public ArchiveRetentionJob(AppProperties properties, AlertRepository alertRepository) {
        this.properties = properties;
        this.alertRepository = alertRepository;
    }

    @Scheduled(cron = "${app.retention.cleanup-cron:0 0 * * * *}")
    public void cleanup() {
        if (!properties.retention().enabled() || properties.retention().archiveTtl().isZero()
                || properties.retention().archiveTtl().isNegative()) {
            return;
        }
        Instant cutoff = Instant.now().minus(properties.retention().archiveTtl());
        int deleted = alertRepository.deleteResolvedOlderThan(cutoff);
        if (deleted > 0) {
            log.info("Archive retention deleted {} resolved alerts older than {}", deleted, cutoff);
        }
    }
}

package com.alertviewer.retention;

import com.alertviewer.config.AppProperties;
import com.alertviewer.repository.AlertStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
@ConditionalOnProperty(name = "app.storage.mode", havingValue = "postgres", matchIfMissing = true)
public class ArchiveRetentionJob {

    private static final Logger log = LoggerFactory.getLogger(ArchiveRetentionJob.class);

    private final AppProperties properties;
    private final AlertStorage alertStorage;

    public ArchiveRetentionJob(AppProperties properties, AlertStorage alertStorage) {
        this.properties = properties;
        this.alertStorage = alertStorage;
    }

    @Scheduled(cron = "${app.retention.cleanup-cron:0 0 * * * *}")
    public void cleanup() {
        if (!properties.retention().enabled() || properties.retention().archiveTtl().isZero()
                || properties.retention().archiveTtl().isNegative()) {
            return;
        }
        Instant cutoff = Instant.now().minus(properties.retention().archiveTtl());
        int deleted = alertStorage.purgeResolvedBefore(cutoff);
        if (deleted > 0) {
            log.info("Archive retention deleted {} resolved alerts older than {}", deleted, cutoff);
        }
    }
}

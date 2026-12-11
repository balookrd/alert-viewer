package com.alertviewer.repository;

import com.alertviewer.domain.AlertRecord;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Abstraction for storing and querying active alerts and optional historical archive.
 */
public interface AlertStorage {

    record SyncOutcome(int upsertedCount, int resolvedCount) {
    }

    SyncOutcome reconcileSnapshot(String sourceId, List<AlertRecord> snapshot, Instant syncTime);

    ActiveAlertsResult queryActive(AlertFilter filter);

    AlertPage queryArchive(AlertFilter filter, int page, int size);

    Optional<AlertRecord> loadById(long id);

    List<String> listEnvironments();

    long totalAlertCount();

    long countArchived();

    int purgeResolvedBefore(Instant cutoff);
}

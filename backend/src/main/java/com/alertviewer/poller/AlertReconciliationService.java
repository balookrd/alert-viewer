package com.alertviewer.poller;

import com.alertviewer.domain.AlertRecord;
import com.alertviewer.repository.AlertStorage;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

@Service
public class AlertReconciliationService {

    private final AlertStorage alertStorage;

    public AlertReconciliationService(AlertStorage alertStorage) {
        this.alertStorage = alertStorage;
    }

    public ReconciliationOutcome reconcile(String sourceId, List<AlertRecord> snapshot, Instant syncTime) {
        AlertStorage.SyncOutcome outcome = alertStorage.reconcileSnapshot(sourceId, snapshot, syncTime);
        return new ReconciliationOutcome(outcome.upsertedCount(), outcome.resolvedCount());
    }

    public record ReconciliationOutcome(int upsertedCount, int resolvedCount) {
    }
}

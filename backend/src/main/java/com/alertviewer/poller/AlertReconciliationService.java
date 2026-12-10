package com.alertviewer.poller;

import com.alertviewer.domain.AlertRecord;
import com.alertviewer.repository.AlertRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
public class AlertReconciliationService {

    private final AlertRepository alertRepository;

    public AlertReconciliationService(AlertRepository alertRepository) {
        this.alertRepository = alertRepository;
    }

    @Transactional
    public ReconciliationOutcome reconcile(String sourceId, List<AlertRecord> snapshot, Instant syncTime) {
        alertRepository.upsertBatch(snapshot);
        int resolved = alertRepository.resolveMissing(sourceId, snapshot, syncTime);
        return new ReconciliationOutcome(snapshot.size(), resolved);
    }

    public record ReconciliationOutcome(int upsertedCount, int resolvedCount) {
    }
}

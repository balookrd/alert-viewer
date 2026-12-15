package com.alertviewer.poller;

import java.time.Instant;
import java.util.List;

public record SourceStatus(
        String id,
        String name,
        String baseUrl,
        List<String> baseUrls,
        boolean enabled,
        List<String> filters,
        SyncState syncState,
        Instant lastSyncAt,
        Instant lastSuccessAt,
        Integer lastAlertCount,
        String lastError,
        String instanceColumnTitle
) {
    public enum SyncState {
        PENDING,
        OK,
        ERROR,
        DISABLED
    }
}

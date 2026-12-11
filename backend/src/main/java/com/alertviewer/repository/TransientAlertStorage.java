package com.alertviewer.repository;

import com.alertviewer.domain.AlertRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Repository
@ConditionalOnProperty(name = "app.storage.mode", havingValue = "memory")
public class TransientAlertStorage implements AlertStorage {

    private final Map<String, List<AlertRecord>> buckets = new ConcurrentHashMap<>();
    private final Map<String, Long> idMap = new ConcurrentHashMap<>();
    private final AtomicLong idGen = new AtomicLong(1);

    @Override
    public synchronized SyncOutcome reconcileSnapshot(String sourceId, List<AlertRecord> snapshot, Instant syncTime) {
        List<AlertRecord> prev = buckets.getOrDefault(sourceId, List.of());
        Map<String, AlertRecord> prevByKey = new HashMap<>(prev.size());
        for (AlertRecord old : prev) {
            prevByKey.putIfAbsent(compositeKey(old), old);
        }

        Set<String> nextKeys = new HashSet<>(snapshot.size());
        List<AlertRecord> next = new ArrayList<>(snapshot.size());
        for (AlertRecord a : snapshot) {
            String k = compositeKey(a);
            if (!nextKeys.add(k)) {
                continue;
            }
            long id = idMap.computeIfAbsent(k, x -> idGen.getAndIncrement());
            AlertRecord existing = prevByKey.get(k);
            Instant stableStartsAt = existing != null && existing.startsAt() != null ? existing.startsAt() : a.startsAt();
            next.add(new AlertRecord(
                    id, a.sourceId(), a.fingerprint(), a.alertName(), a.severity(),
                    a.env(), a.alertGroup(), a.state(), a.silencedBy(), a.inhibitedBy(),
                    a.labels(), a.annotations(), a.generatorUrl(),
                    stableStartsAt, a.endsAt(), a.sourceUpdatedAt(), a.lastSeenAt(), null
            ));
        }
        int resolved = 0;
        for (AlertRecord old : prev) {
            if (!nextKeys.contains(compositeKey(old))) {
                resolved++;
            }
        }
        String sourcePrefix = sourceId + ":";
        idMap.keySet().removeIf(k -> k.startsWith(sourcePrefix) && !nextKeys.contains(k));
        buckets.put(sourceId, List.copyOf(next));
        return new SyncOutcome(next.size(), resolved);
    }

    private static String compositeKey(AlertRecord a) {
        return a.sourceId() + ":" + a.fingerprint();
    }

    @Override
    public ActiveAlertsResult queryActive(AlertFilter filter) {
        Map<String, Long> sevCounts = new LinkedHashMap<>();
        Map<String, Long> stateCounts = new LinkedHashMap<>();
        List<AlertRecord> filtered = new ArrayList<>();
        long total = 0;
        for (List<AlertRecord> list : buckets.values()) {
            for (AlertRecord r : list) {
                total++;
                stateCounts.merge(r.state().name(), 1L, Long::sum);
                sevCounts.merge(r.severity(), 1L, Long::sum);
                if (InMemoryQuerySupport.accept(r, filter)) {
                    filtered.add(r);
                }
            }
        }
        filtered.sort(InMemoryQuerySupport.sortOrder(filter.sort()));
        return new ActiveAlertsResult(filtered, sevCounts, stateCounts, total);
    }

    @Override
    public AlertPage queryArchive(AlertFilter filter, int page, int size) {
        return new AlertPage(List.of(), Math.max(0, page), Math.max(1, size), 0, 0);
    }

    @Override
    public Optional<AlertRecord> loadById(long id) {
        for (List<AlertRecord> list : buckets.values()) {
            for (AlertRecord r : list) {
                if (r.id() != null && r.id() == id) {
                    return Optional.of(r);
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public List<String> listEnvironments() {
        List<String> envs = new ArrayList<>();
        for (List<AlertRecord> list : buckets.values()) {
            for (AlertRecord r : list) {
                if (r.env() != null && !r.env().isBlank() && !envs.contains(r.env())) {
                    envs.add(r.env());
                }
            }
        }
        envs.sort(String::compareTo);
        return envs;
    }

    @Override
    public long totalAlertCount() {
        long sum = 0;
        for (List<AlertRecord> list : buckets.values()) {
            sum += list.size();
        }
        return sum;
    }

    @Override
    public long countArchived() {
        return 0L;
    }

    @Override
    public int purgeResolvedBefore(Instant cutoff) {
        return 0;
    }
}

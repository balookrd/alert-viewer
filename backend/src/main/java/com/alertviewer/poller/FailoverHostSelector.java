package com.alertviewer.poller;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class FailoverHostSelector {

    private final Map<List<String>, Integer> stickyIndexByPool = new ConcurrentHashMap<>();

    public List<String> orderedHosts(List<String> pool) {
        if (pool == null || pool.isEmpty()) {
            return List.of();
        }
        int size = pool.size();
        if (size == 1) {
            return List.copyOf(pool);
        }
        int start = stickyIndexByPool.getOrDefault(pool, 0);
        if (start < 0 || start >= size) {
            start = 0;
        }
        List<String> ordered = new ArrayList<>(size);
        for (int offset = 0; offset < size; offset++) {
            ordered.add(pool.get((start + offset) % size));
        }
        return List.copyOf(ordered);
    }

    public void markSuccess(List<String> pool, String host) {
        if (pool == null || pool.isEmpty() || host == null) {
            return;
        }
        int idx = pool.indexOf(host);
        if (idx >= 0) {
            stickyIndexByPool.put(List.copyOf(pool), idx);
        }
    }
}

package com.alertviewer.sse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

@Component
public class AlertSseBroadcaster {

    private static final Logger log = LoggerFactory.getLogger(AlertSseBroadcaster.class);
    private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();

    public SseEmitter register() {
        SseEmitter emitter = new SseEmitter(0L);
        emitters.add(emitter);
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> {
            emitter.complete();
            emitters.remove(emitter);
        });
        emitter.onError(ex -> emitters.remove(emitter));

        sendToOne(emitter, "connected", Map.of("timestamp", Instant.now().toString()));
        return emitter;
    }

    public void broadcastSyncCompleted(String sourceId, int upsertedCount, int resolvedCount, String syncState) {
        broadcast("sync-completed", Map.of(
                "sourceId", sourceId,
                "upsertedCount", upsertedCount,
                "resolvedCount", resolvedCount,
                "syncState", syncState,
                "timestamp", Instant.now().toString()
        ));
    }

    @Scheduled(fixedRate = 15000)
    public void sendHeartbeat() {
        if (emitters.isEmpty()) {
            return;
        }
        broadcast("heartbeat", Map.of("timestamp", Instant.now().toString()));
    }

    private void broadcast(String eventName, Object payload) {
        for (SseEmitter emitter : emitters) {
            sendToOne(emitter, eventName, payload);
        }
    }

    private void sendToOne(SseEmitter emitter, String eventName, Object payload) {
        try {
            emitter.send(SseEmitter.event().name(eventName).data(payload));
        } catch (IOException | IllegalStateException ex) {
            log.debug("Removing dead SSE emitter: {}", ex.getMessage());
            emitters.remove(emitter);
        }
    }
}

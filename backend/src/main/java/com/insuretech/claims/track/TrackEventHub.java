package com.insuretech.claims.track;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Keeps the open tracker pages per tracking code and tells them "something changed" after a status change commits.
 * The event carries no data: the page re-fetches {@code /api/track/{code}}, so it can never show stale or
 * uncommitted state, and a missed event is repaired by the next fetch or the page's polling fallback.
 */
@Component
public class TrackEventHub {

    private static final Logger log = LoggerFactory.getLogger(TrackEventHub.class);
    private static final long TIMEOUT_MS = 30 * 60 * 1000L; // the browser reconnects on its own

    private final Map<String, Set<SseEmitter>> subscribers = new ConcurrentHashMap<>();

    public SseEmitter subscribe(String trackingCode) {
        SseEmitter emitter = new SseEmitter(TIMEOUT_MS);
        register(trackingCode, emitter);
        try {
            emitter.send(SseEmitter.event().name("ready").data("ok")); // flushes headers so onopen fires
        } catch (IOException | RuntimeException e) {
            remove(trackingCode, emitter);
        }
        return emitter;
    }

    void register(String trackingCode, SseEmitter emitter) {
        subscribers.computeIfAbsent(trackingCode, k -> ConcurrentHashMap.newKeySet()).add(emitter);
        emitter.onCompletion(() -> remove(trackingCode, emitter));
        emitter.onTimeout(emitter::complete);
        emitter.onError(t -> remove(trackingCode, emitter));
    }

    /** Runs only if the status-change transaction committed; a rollback emits nothing. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onClaimChanged(ClaimChangedEvent event) {
        publish(event.trackingCode());
    }

    public void publish(String trackingCode) {
        for (SseEmitter emitter : snapshot(trackingCode)) {
            try {
                emitter.send(SseEmitter.event().name("changed").data("changed"));
            } catch (IOException | RuntimeException e) {
                remove(trackingCode, emitter); // the page went away
                log.debug("Dropped a tracker subscriber: {}", e.getClass().getSimpleName());
            }
        }
    }

    public int subscriberCount(String trackingCode) {
        Set<SseEmitter> set = subscribers.get(trackingCode);
        return set == null ? 0 : set.size();
    }

    void closeAll(String trackingCode) {
        snapshot(trackingCode).forEach(SseEmitter::complete);
    }

    private List<SseEmitter> snapshot(String trackingCode) {
        Set<SseEmitter> set = subscribers.get(trackingCode);
        return set == null ? List.of() : new ArrayList<>(set);
    }

    private void remove(String trackingCode, SseEmitter emitter) {
        subscribers.computeIfPresent(trackingCode, (k, set) -> {
            set.remove(emitter);
            return set.isEmpty() ? null : set;
        });
    }
}

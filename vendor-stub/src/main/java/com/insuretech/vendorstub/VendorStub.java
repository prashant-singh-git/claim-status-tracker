package com.insuretech.vendorstub;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.time.Clock;
import org.springframework.stereotype.Service;

/**
 * The vendor's behaviour. Order of checks per call: rate limit, latency, idempotency replay, random failure, store.
 * A failed (503) call stores nothing, so a retry with the same key is processed normally.
 */
@Service
public class VendorStub {

    public record MessageRequest(String recipient, String channel, String template, Map<String, Object> payload) {
    }

    public record StoredMessage(String id, Instant receivedAt, String idempotencyKey, String recipient,
                                String channel, String template, Map<String, Object> payload) {
    }

    public sealed interface Outcome permits Accepted, RateLimited, Unavailable {
    }

    public record Accepted(String messageId) implements Outcome {
    }

    public record RateLimited(int retryAfterSeconds) implements Outcome {
    }

    public record Unavailable() implements Outcome {
    }

    private record Remembered(String messageId, Instant at) {
    }

    private final StubProperties props;
    private final Clock clock;
    private final Random random = new Random();
    private final Object lock = new Object();
    private final Deque<Instant> window = new ArrayDeque<>();
    private final List<StoredMessage> messages = new ArrayList<>();
    private final Map<String, Remembered> keys = new HashMap<>();

    public VendorStub(StubProperties props, Clock clock) {
        this.props = props;
        this.clock = clock;
    }

    public Outcome accept(MessageRequest req, String idempotencyKey) {
        synchronized (lock) {
            Instant now = clock.instant();
            Instant cutoff = now.minusMillis(1000);
            while (!window.isEmpty() && !window.peekFirst().isAfter(cutoff)) {
                window.pollFirst();
            }
            if (window.size() >= props.getRateLimitPerSec()) {
                return new RateLimited(1);
            }
            window.addLast(now);
        }

        sleepRandomLatency();

        synchronized (lock) {
            Instant now = clock.instant();
            if (idempotencyKey != null) {
                Remembered seen = keys.get(idempotencyKey);
                if (seen != null) {
                    if (seen.at().plus(Duration.ofHours(props.getIdempotencyTtlHours())).isAfter(now)) {
                        return new Accepted(seen.messageId());
                    }
                    keys.remove(idempotencyKey);
                }
            }
            if (random.nextDouble() < props.getFailureRate()) {
                return new Unavailable();
            }
            String id = "msg-" + UUID.randomUUID();
            messages.add(new StoredMessage(id, now, idempotencyKey, req.recipient(), req.channel(), req.template(),
                    req.payload()));
            if (idempotencyKey != null) {
                keys.put(idempotencyKey, new Remembered(id, now));
            }
            return new Accepted(id);
        }
    }

    /** Newest first. */
    public List<StoredMessage> messages() {
        synchronized (lock) {
            List<StoredMessage> copy = new ArrayList<>(messages);
            Collections.reverse(copy);
            return copy;
        }
    }

    public void reset() {
        synchronized (lock) {
            messages.clear();
            keys.clear();
            window.clear();
        }
    }

    private void sleepRandomLatency() {
        int min = props.getMinLatencyMs();
        int max = props.getMaxLatencyMs();
        if (max <= 0) {
            return;
        }
        long ms = min + (long) (random.nextDouble() * Math.max(0, max - min));
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

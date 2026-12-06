package com.insuretech.claims.dispatch;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Allows at most {@code perSecond} acquisitions in ANY rolling one-second window. A token bucket would allow a
 * burst of twice that across a window boundary, which would trip the vendor's hard 5 requests/second limit.
 */
public class SlidingWindowLimiter {

    private final int perSecond;
    private final Clock clock;
    private final Deque<Instant> granted = new ArrayDeque<>();

    public SlidingWindowLimiter(int perSecond, Clock clock) {
        this.perSecond = perSecond;
        this.clock = clock;
    }

    public synchronized void reset() {
        granted.clear();
    }

    public synchronized boolean tryAcquire() {
        Instant now = clock.instant();
        if (!granted.isEmpty() && granted.peekLast().isAfter(now)) {
            granted.clear(); // the clock stepped backwards: old grants would otherwise count until it catches up
        }
        Instant cutoff = now.minusMillis(1000);
        while (!granted.isEmpty() && !granted.peekFirst().isAfter(cutoff)) {
            granted.pollFirst();
        }
        if (granted.size() >= perSecond) {
            return false;
        }
        granted.addLast(now);
        return true;
    }
}

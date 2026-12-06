package com.insuretech.claims.dispatch;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * When to retry a failed send. Exponential backoff (5 s doubling, capped at 1 h) with +/-20% jitter. Gives up after
 * 15 attempts or 12 hours from the notification's creation: always inside the vendor's 24-hour idempotency window,
 * so a late retry can never be treated as a brand-new message.
 */
@Component
public class RetryPolicy {

    private final Duration base;
    private final Duration cap;
    private final int maxAttempts;
    private final Duration budget;
    private final double jitter;

    public RetryPolicy() {
        this(Duration.ofSeconds(5), Duration.ofHours(1), 15, Duration.ofHours(12), 0.2);
    }

    public RetryPolicy(Duration base, Duration cap, int maxAttempts, Duration budget, double jitter) {
        this.base = base;
        this.cap = cap;
        this.maxAttempts = maxAttempts;
        this.budget = budget;
        this.jitter = jitter;
    }

    /**
     * @param attemptsMade  attempts so far, including the one that just failed
     * @param retryAfter    the vendor's hint (HTTP Retry-After), or null
     * @param jitterRandom  a value in [0, 1); 0.5 means "no jitter"
     * @return the next attempt time, or empty when the notification should be given up on
     */
    public Optional<Instant> nextAttemptAt(int attemptsMade, Instant now, Instant createdAt, Duration retryAfter,
                                           double jitterRandom) {
        if (attemptsMade >= maxAttempts || now.isAfter(createdAt.plus(budget))) {
            return Optional.empty();
        }
        double exponent = Math.min(attemptsMade - 1, 30);
        double backoffMs = Math.min((double) cap.toMillis(), base.toMillis() * Math.pow(2, exponent));
        double factor = 1 + jitter * (2 * jitterRandom - 1);
        Duration delay = Duration.ofMillis(Math.round(backoffMs * factor));
        if (retryAfter != null && retryAfter.compareTo(delay) > 0) {
            delay = retryAfter.compareTo(budget) > 0 ? budget : retryAfter; // a hostile value must not overflow
        }
        // never schedule past the budget: that is what keeps every retry inside the vendor's idempotency window
        Instant deadline = createdAt.plus(budget);
        Instant next = now.plus(delay);
        return Optional.of(next.isAfter(deadline) ? deadline : next);
    }
}

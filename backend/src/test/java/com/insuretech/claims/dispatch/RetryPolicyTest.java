package com.insuretech.claims.dispatch;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class RetryPolicyTest {

    static final Instant T = Instant.parse("2026-12-05T10:00:00Z");
    RetryPolicy policy = new RetryPolicy();

    Duration delayAfter(int attemptsMade, double jitterRandom) {
        return Duration.between(T, policy.nextAttemptAt(attemptsMade, T, T, null, jitterRandom).orElseThrow());
    }

    @Test
    void backoffDoubles_andCapsAtOneHour() {
        // jitterRandom 0.5 means "no jitter"
        assertThat(delayAfter(1, 0.5)).isEqualTo(Duration.ofSeconds(5));
        assertThat(delayAfter(2, 0.5)).isEqualTo(Duration.ofSeconds(10));
        assertThat(delayAfter(3, 0.5)).isEqualTo(Duration.ofSeconds(20));
        assertThat(delayAfter(10, 0.5)).isEqualTo(Duration.ofSeconds(2560));
        assertThat(delayAfter(11, 0.5)).isEqualTo(Duration.ofHours(1));
        assertThat(delayAfter(14, 0.5)).isEqualTo(Duration.ofHours(1));
    }

    @Test
    void retryAfterLongerThanBackoff_wins() {
        Instant next = policy.nextAttemptAt(1, T, T, Duration.ofSeconds(30), 0.5).orElseThrow();
        assertThat(next).isEqualTo(T.plusSeconds(30));
    }

    @Test
    void retryAfterShorterThanBackoff_isIgnored() {
        Instant next = policy.nextAttemptAt(1, T, T, Duration.ofSeconds(1), 0.5).orElseThrow();
        assertThat(next).isEqualTo(T.plusSeconds(5));
    }

    @Test
    void givesUpAfter15Attempts() {
        assertThat(policy.nextAttemptAt(14, T, T, null, 0.5)).isPresent();
        assertThat(policy.nextAttemptAt(15, T, T, null, 0.5)).isEmpty();
    }

    @Test
    void givesUpAfter12HoursFromCreation() {
        assertThat(policy.nextAttemptAt(2, T.plus(Duration.ofHours(12)), T, null, 0.5)).isPresent();
        assertThat(policy.nextAttemptAt(2, T.plus(Duration.ofHours(12)).plusSeconds(1), T, null, 0.5)).isEmpty();
    }

    @Test
    void jitterStaysWithinTwentyPercent() {
        assertThat(delayAfter(1, 0.0)).isEqualTo(Duration.ofMillis(4000));
        assertThat(delayAfter(1, 0.999999)).isBetween(Duration.ofMillis(5900), Duration.ofMillis(6000));
        assertThat(delayAfter(5, 0.0)).isEqualTo(Duration.ofMillis(64_000)); // 80s * 0.8
    }

    @Test
    void retryAfter_isClampedToTheBudgetDeadline_andCannotOverflow() {
        Instant next = policy.nextAttemptAt(1, T, T, Duration.ofSeconds(Long.MAX_VALUE / 4), 0.5).orElseThrow();
        assertThat(next).isEqualTo(T.plus(Duration.ofHours(12)));
        Instant late = T.plus(Duration.ofHours(11));
        assertThat(policy.nextAttemptAt(1, late, T, Duration.ofDays(1), 0.5).orElseThrow())
                .isEqualTo(T.plus(Duration.ofHours(12)));
    }
}

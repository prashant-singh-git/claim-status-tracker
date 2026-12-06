package com.insuretech.claims.dispatch;

import static org.assertj.core.api.Assertions.assertThat;

import com.insuretech.claims.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SlidingWindowLimiterTest {

    @Test
    void neverExceedsFourPerSecond_inOneInstant() {
        MutableClock clock = new MutableClock();
        SlidingWindowLimiter limiter = new SlidingWindowLimiter(4, clock);

        int granted = 0;
        for (int i = 0; i < 10; i++) {
            if (limiter.tryAcquire()) {
                granted++;
            }
        }
        assertThat(granted).isEqualTo(4);

        clock.advance(Duration.ofMillis(1001));
        granted = 0;
        for (int i = 0; i < 10; i++) {
            if (limiter.tryAcquire()) {
                granted++;
            }
        }
        assertThat(granted).isEqualTo(4);
    }

    @Test
    void clockStepping_backwards_doesNotBlockTheLimiterUntilTheOldTimeReturns() {
        MutableClock clock = new MutableClock();
        SlidingWindowLimiter limiter = new SlidingWindowLimiter(4, clock);
        clock.advance(Duration.ofHours(2));
        for (int i = 0; i < 4; i++) {
            assertThat(limiter.tryAcquire()).isTrue();
        }
        assertThat(limiter.tryAcquire()).isFalse();

        clock.set(clock.instant().minus(Duration.ofHours(2))); // NTP step or a test resetting the clock

        assertThat(limiter.tryAcquire()).isTrue();
    }

    @Test
    void noOneSecondWindowEverContainsMoreThanFour() {
        MutableClock clock = new MutableClock();
        SlidingWindowLimiter limiter = new SlidingWindowLimiter(4, clock);
        List<Instant> granted = new ArrayList<>();

        for (int ms = 0; ms < 6000; ms += 10) { // hammer it every 10 ms for 6 seconds
            if (limiter.tryAcquire()) {
                granted.add(clock.instant());
            }
            clock.advance(Duration.ofMillis(10));
        }

        assertThat(granted).hasSizeGreaterThanOrEqualTo(20); // it does let traffic through
        for (Instant start : granted) {
            Instant end = start.plusMillis(1000);
            long inWindow = granted.stream().filter(t -> !t.isBefore(start) && t.isBefore(end)).count();
            assertThat(inWindow).as("grants in the second starting %s", start).isLessThanOrEqualTo(4);
        }
    }
}

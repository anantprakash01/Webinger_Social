package com.webinger.collab.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class SlidingWindowLimiterTest {
    static final Instant T0 = Instant.parse("2026-12-05T10:00:00Z");

    @Test
    void allowsTheLimitInAnyWindowThenSaysHowLongToWait() {
        var l = new SlidingWindowLimiter(3, Duration.ofMinutes(1));
        assertThat(l.tryAcquire("a", T0)).isZero();
        assertThat(l.tryAcquire("a", T0.plusSeconds(10))).isZero();
        assertThat(l.tryAcquire("a", T0.plusSeconds(20))).isZero();
        // The fourth must wait until the first leaves the window (60 s after it).
        assertThat(l.tryAcquire("a", T0.plusSeconds(30))).isEqualTo(30);
        assertThat(l.tryAcquire("a", T0.plusMillis(59_500))).isEqualTo(1);
        // A refused attempt does not count, so at 60 s one slot is free again.
        assertThat(l.tryAcquire("a", T0.plusSeconds(60))).isZero();
        assertThat(l.tryAcquire("a", T0.plusSeconds(61))).isEqualTo(9);
    }

    @Test
    void keysAreIndependentAndQuietKeysAreForgotten() {
        var l = new SlidingWindowLimiter(1, Duration.ofMinutes(15));
        assertThat(l.tryAcquire("ip:1", T0)).isZero();
        assertThat(l.tryAcquire("ip:2", T0)).isZero();
        assertThat(l.tryAcquire("ip:1", T0.plusSeconds(1))).isEqualTo(899);
        l.sweep(T0.plus(Duration.ofMinutes(10)));
        assertThat(l.trackedKeys()).isEqualTo(2);
        l.sweep(T0.plus(Duration.ofMinutes(16)));
        assertThat(l.trackedKeys()).isZero();
    }
}

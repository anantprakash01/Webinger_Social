package com.webinger.collab.security;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * At most `limit` events per key in any `window` (a sliding log: exact, and small at these limits). In memory, so
 * each instance counts on its own; move the counters to Redis when the API runs on more than one instance.
 */
public final class SlidingWindowLimiter {
    private final int limit;
    private final Duration window;
    private final Map<String, Deque<Instant>> events = new ConcurrentHashMap<>();

    public SlidingWindowLimiter(int limit, Duration window) {
        if (limit < 1) throw new IllegalArgumentException("limit must be at least 1");
        this.limit = limit;
        this.window = window;
    }

    /** Records one event for the key. Returns 0 when allowed, else the whole seconds to wait (at least 1). */
    public long tryAcquire(String key, Instant now) {
        Deque<Instant> log = events.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (log) {
            Instant cutoff = now.minus(window);
            while (!log.isEmpty() && !log.peekFirst().isAfter(cutoff)) log.pollFirst();
            if (log.size() >= limit) {
                long millis = Duration.between(now, log.peekFirst().plus(window)).toMillis();
                return Math.max(1, (millis + 999) / 1000);
            }
            log.addLast(now);
            return 0;
        }
    }

    /** Drops keys with nothing left in the window, so memory stays bounded by recent traffic. */
    public void sweep(Instant now) {
        Instant cutoff = now.minus(window);
        events.entrySet().removeIf(e -> {
            synchronized (e.getValue()) {
                return e.getValue().isEmpty() || !e.getValue().peekLast().isAfter(cutoff);
            }
        });
    }

    int trackedKeys() {
        return events.size();
    }
}

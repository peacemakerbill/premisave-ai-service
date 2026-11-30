package com.premisave.ai.security;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** A fixed one minute window per person, so one chat cannot drain the provider key. In memory: each copy of the service counts for itself. */
public class RateLimiter {

    private record Window(long minute, int count) {
    }

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final Clock clock;

    public RateLimiter(Clock clock) {
        this.clock = clock;
    }

    /** True when the call is allowed. A limit of 0 or less switches limiting off. */
    public boolean allow(String who, int perMinute) {
        if (perMinute <= 0) {
            return true;
        }
        long minute = clock.millis() / 60_000L;
        Window w = windows.merge(who, new Window(minute, 1), (old, fresh) -> old.minute() == minute ? new Window(minute, old.count() + 1) : fresh);
        if (windows.size() > 5000) {
            windows.entrySet().removeIf(e -> e.getValue().minute() < minute);
        }
        return w.count() <= perMinute;
    }
}

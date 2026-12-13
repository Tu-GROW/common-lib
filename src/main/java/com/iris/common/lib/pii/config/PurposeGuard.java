package com.iris.common.lib.pii.config;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.LongSupplier;

/**
 * Denies decrypt/lookup unless (1) a purpose scope is active, (2) the purpose is on the allowlist, and
 * (3) the purpose is under its per-minute limit. Limits are per JVM (multiply by replica count).
 * The allowlist and limits belong in reviewed configuration, so bulk access needs a visible, approved change.
 */
public class PurposeGuard implements PiiAccessGuard {

    private static final System.Logger LOG = System.getLogger(PurposeGuard.class.getName());
    private static final long WINDOW_MS = 60_000;

    private final Set<String> allowed;
    private final int defaultPerMinute;
    private final Map<String, Integer> perMinute;
    private final LongSupplier clockMillis;
    private final ConcurrentMap<String, Window> windows = new ConcurrentHashMap<>();

    private static final class Window {
        long start;
        long count;
        boolean warned;
    }

    public PurposeGuard(Set<String> allowed, int defaultPerMinute, Map<String, Integer> perMinute) {
        this(allowed, defaultPerMinute, perMinute, System::currentTimeMillis);
    }

    public PurposeGuard(Set<String> allowed, int defaultPerMinute, Map<String, Integer> perMinute, LongSupplier clockMillis) {
        this.allowed = Set.copyOf(allowed);
        this.defaultPerMinute = defaultPerMinute;
        this.perMinute = Map.copyOf(perMinute);
        this.clockMillis = clockMillis;
    }

    @Override public void beforeDecrypt() { check("decrypt"); }

    @Override public void beforeLookup(String field) { check("lookup"); }

    private void check(String op) {
        String purpose = PiiAccess.currentPurpose().orElse(null);
        if (purpose == null) throw deny(op, null, "no purpose scope active");
        if (!allowed.contains(purpose)) throw deny(op, purpose, "purpose not allowed");

        int limit = perMinute.getOrDefault(purpose, defaultPerMinute);
        Window w = windows.computeIfAbsent(purpose + "/" + op, k -> new Window());
        synchronized (w) {
            long now = clockMillis.getAsLong();
            if (now - w.start >= WINDOW_MS) {
                w.start = now;
                w.count = 0;
                w.warned = false;
            }
            if (w.count >= limit) throw deny(op, purpose, "rate limit exceeded (" + limit + "/min)");
            w.count++;
            if (!w.warned && w.count >= Math.max(1L, (long) (limit * 0.8))) {
                w.warned = true;
                LOG.log(System.Logger.Level.WARNING, "PII {0} for purpose {1} at {2} of {3} per-minute limit",
                        op, purpose, w.count, limit);
            }
        }
    }

    private static PiiAccessDeniedException deny(String op, String purpose, String reason) {
        LOG.log(System.Logger.Level.WARNING, "PII access denied: op={0} purpose={1} reason={2}", op, purpose, reason);
        return new PiiAccessDeniedException("PII " + op + " denied: " + reason);
    }
}

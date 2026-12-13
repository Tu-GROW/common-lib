package com.iris.common.lib.crypto.config;

import com.iris.common.lib.pii.config.PiiAccess;
import com.iris.common.lib.pii.config.PiiAccessDeniedException;
import com.iris.common.lib.pii.config.PurposeGuard;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class PurposeGuardTest {

    @Test
    void deniesWhenNoPurposeScopeIsActive() {
        PurposeGuard g = new PurposeGuard(Set.of("p"), 10, Map.of());
        assertThrows(PiiAccessDeniedException.class, g::beforeDecrypt);
        assertThrows(PiiAccessDeniedException.class, () -> g.beforeLookup("email"));
    }

    @Test
    void deniesPurposesThatAreNotOnTheAllowlist() {
        PurposeGuard g = new PurposeGuard(Set.of("p"), 10, Map.of());
        PiiAccess.run("other", () -> assertThrows(PiiAccessDeniedException.class, g::beforeDecrypt));
        PiiAccess.run("p", g::beforeDecrypt);
    }

    @Test
    void anEmptyAllowlistDeniesEverything() {
        PurposeGuard g = new PurposeGuard(Set.of(), 10, Map.of());
        PiiAccess.run("p", () -> assertThrows(PiiAccessDeniedException.class, g::beforeDecrypt));
    }

    @Test
    void perPurposeLimitOverridesTheDefault() {
        PurposeGuard g = new PurposeGuard(Set.of("a", "b"), 5, Map.of("b", 1), () -> 0L);
        PiiAccess.run("a", () -> { for (int i = 0; i < 5; i++) g.beforeDecrypt(); });
        PiiAccess.run("a", () -> assertThrows(PiiAccessDeniedException.class, g::beforeDecrypt));
        PiiAccess.run("b", g::beforeDecrypt);
        PiiAccess.run("b", () -> assertThrows(PiiAccessDeniedException.class, g::beforeDecrypt));
    }

    @Test
    void decryptAndLookupAreCountedSeparately() {
        PurposeGuard g = new PurposeGuard(Set.of("p"), 1, Map.of(), () -> 0L);
        PiiAccess.run("p", () -> {
            g.beforeDecrypt();
            g.beforeLookup("email");
            assertThrows(PiiAccessDeniedException.class, g::beforeDecrypt);
            assertThrows(PiiAccessDeniedException.class, () -> g.beforeLookup("email"));
        });
    }

    @Test
    void purposesAreCountedIndependently() {
        PurposeGuard g = new PurposeGuard(Set.of("a", "b"), 1, Map.of(), () -> 0L);
        PiiAccess.run("a", g::beforeDecrypt);
        PiiAccess.run("b", g::beforeDecrypt);   // a being at its limit does not affect b
    }

    @Test
    void limitsResetEachMinute() {
        long[] now = {0};
        PurposeGuard g = new PurposeGuard(Set.of("p"), 1, Map.of(), () -> now[0]);
        PiiAccess.run("p", g::beforeDecrypt);
        PiiAccess.run("p", () -> assertThrows(PiiAccessDeniedException.class, g::beforeDecrypt));
        now[0] = 59_999;
        PiiAccess.run("p", () -> assertThrows(PiiAccessDeniedException.class, g::beforeDecrypt));
        now[0] = 60_000;
        PiiAccess.run("p", g::beforeDecrypt);
    }

    @Test
    void denialMessagesNameTheReasonButNoData() {
        PurposeGuard g = new PurposeGuard(Set.of("p"), 10, Map.of());
        PiiAccessDeniedException e = assertThrows(PiiAccessDeniedException.class, g::beforeDecrypt);
        assertTrue(e.getMessage().contains("no purpose"));
    }

    @Test
    void exactlyTheLimitSucceedsUnderConcurrency() throws Exception {
        int threads = 8, attemptsEach = 200, limit = 500;
        PurposeGuard g = new PurposeGuard(Set.of("p"), limit, Map.of(), () -> 0L);
        AtomicInteger ok = new AtomicInteger();
        AtomicInteger denied = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    for (int i = 0; i < attemptsEach; i++) {
                        PiiAccess.run("p", () -> {
                            try {
                                g.beforeDecrypt();
                                ok.incrementAndGet();
                            } catch (PiiAccessDeniedException e) {
                                denied.incrementAndGet();
                            }
                        });
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : futures) f.get(20, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(limit, ok.get());
        assertEquals(threads * attemptsEach - limit, denied.get());
    }
}

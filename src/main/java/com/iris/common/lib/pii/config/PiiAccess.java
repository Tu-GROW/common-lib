package com.iris.common.lib.pii.config;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Thread-bound "purpose" scope. Decrypt and lookup are denied unless a scope is active (see PurposeGuard).
 * The scope is a ThreadLocal: it does NOT follow work handed to other threads (executors, @Async, reactive
 * chains), so enter a scope inside the task itself.
 */
public final class PiiAccess {

    private static final ThreadLocal<String> PURPOSE = new ThreadLocal<>();

    private PiiAccess() {}

    public interface Scope extends AutoCloseable {
        @Override void close();   // no checked exception
    }

    public static Scope enter(String purpose) {
        Objects.requireNonNull(purpose, "purpose");
        String previous = PURPOSE.get();
        PURPOSE.set(purpose);
        return () -> {
            if (previous == null) PURPOSE.remove(); else PURPOSE.set(previous);
        };
    }

    public static <T> T call(String purpose, Supplier<T> body) {
        try (Scope s = enter(purpose)) {
            return body.get();
        }
    }

    public static void run(String purpose, Runnable body) {
        try (Scope s = enter(purpose)) {
            body.run();
        }
    }

    public static Optional<String> currentPurpose() {
        return Optional.ofNullable(PURPOSE.get());
    }
}

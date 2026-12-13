package com.iris.common.lib.pii.config;

/**
 * Hook invoked before any operation that releases plaintext or acts as an equality oracle.
 * This is a SPEED BUMP and an audit/rate-limit point, not a trust boundary: code running in the same JVM
 * can construct its own CryptoService. See SECURITY.md.
 */
public interface PiiAccessGuard {

    /** Before plaintext is returned to the caller. */
    void beforeDecrypt();

    /** Before blind-index candidates are computed for a lookup (confirms whether a guessed value exists). */
    void beforeLookup(String field);

    /** For tests and tools only. */
    PiiAccessGuard ALLOW_ALL = new PiiAccessGuard() {
        @Override public void beforeDecrypt() {}
        @Override public void beforeLookup(String field) {}
    };
}

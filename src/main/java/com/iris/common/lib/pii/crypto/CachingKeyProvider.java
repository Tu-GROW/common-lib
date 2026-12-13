package com.iris.common.lib.pii.crypto;

import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shared logic for key providers: version handling, base64 decode, 32-byte check, in-memory cache.
 * Key names are "enc_v1", "bidx_v1", "enc_v2", ... Versions are immutable, so caching forever is safe.
 */
public abstract class CachingKeyProvider implements KeyProvider {

    private static final System.Logger LOG = System.getLogger(CachingKeyProvider.class.getName());

    private final int encCurrent;
    private final int bidxCurrent;
    private final Map<String, byte[]> cache = new ConcurrentHashMap<>();

    protected CachingKeyProvider(int encCurrent, int bidxCurrent) {
        check("pii.key.current", encCurrent);
        check("pii.bidx.current", bidxCurrent);
        this.encCurrent = encCurrent;
        this.bidxCurrent = bidxCurrent;
    }

    private static void check(String name, int v) {
        if (v < 1 || v > 255) throw new IllegalArgumentException(name + " must be 1..255");
    }

    /** Return the base64 value for the key name, or null if absent. Never log the value. */
    protected abstract String fetch(String keyName);

    /** Fail fast: load the current keys now instead of on first use. Call once at startup. */
    public void verify() {
        encKey(encCurrent);
        bidxKey(bidxCurrent);
        LOG.log(System.Logger.Level.INFO, "PII keys verified: enc v{0}, bidx v{1}", encCurrent, bidxCurrent);
    }

    @Override public int currentEncVersion()  { return encCurrent; }
    @Override public int currentBidxVersion() { return bidxCurrent; }
    @Override public byte[] encKey(int v)     { return get("enc_v" + v); }
    @Override public byte[] bidxKey(int v)    { return get("bidx_v" + v); }

    private byte[] get(String name) {
        return cache.computeIfAbsent(name, n -> {
            String val = fetch(n);
            if (val == null || val.isBlank()) throw new IllegalStateException("Missing PII key: " + n);
            byte[] k = Base64.getDecoder().decode(val.trim());
            if (k.length != 32) throw new IllegalStateException("PII key " + n + " must be 32 bytes");
            LOG.log(System.Logger.Level.DEBUG, "PII key {0} loaded into memory", n);   // name only
            return k;
        });
    }
}

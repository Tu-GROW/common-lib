package com.iris.common.lib.pii.crypto;

import com.iris.common.lib.pii.config.PiiAccessGuard;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * bidx = [1 byte key version][32 byte HMAC-SHA256(key, field || 0x00 || normalizedValue)].
 * The version prefix lets two key versions coexist during rotation: writes use the current version,
 * lookups try minVersion..current. See SPEC.md.
 */
public class BlindIndex {

    private static final System.Logger LOG = System.getLogger(BlindIndex.class.getName());

    private final KeyProvider keys;
    private final int minVersion;
    private final PiiAccessGuard guard;

    public BlindIndex(KeyProvider keys, int minVersion, PiiAccessGuard guard) {
        this.keys = keys;
        this.minVersion = minVersion;
        this.guard = guard;
    }

    /** Index with the current key version (use for writes). */
    public byte[] of(String field, String normalizedValue) {
        return of(field, normalizedValue, keys.currentBidxVersion());
    }

    /** Field name is mixed in so the same value in two columns yields different indexes. */
    public byte[] of(String field, String normalizedValue, int version) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(keys.bidxKey(version), "HmacSHA256"));
            mac.update(field.getBytes(StandardCharsets.UTF_8));
            mac.update((byte) 0);
            byte[] h = mac.doFinal(normalizedValue.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.allocate(1 + h.length).put((byte) version).put(h).array();
        } catch (Exception e) {
            throw new IllegalStateException("bidx failed", e);
        }
    }

    /**
     * All indexes a stored row might carry (use for lookups). Guarded: a lookup is an equality oracle.
     */
    public List<byte[]> candidates(String field, String normalizedValue) {
        guard.beforeLookup(field);
        List<byte[]> out = new ArrayList<>();
        for (int v = minVersion; v <= keys.currentBidxVersion(); v++) {
            out.add(of(field, normalizedValue, v));
        }
        if (LOG.isLoggable(System.Logger.Level.DEBUG)) {
            LOG.log(System.Logger.Level.DEBUG, "PII lookup: field={0} candidateVersions={1}", field, out.size());   // never the value
        }
        return out;
    }

    /**
     * Like {@link #candidates(String, String)} for several acceptable normalized forms of the same input,
     * e.g. while migrating a field from one normalizer to another. Duplicates are removed. Guarded.
     */
    public List<byte[]> candidates(String field, Collection<String> normalizedValues) {
        guard.beforeLookup(field);
        Set<ByteBuffer> seen = new LinkedHashSet<>();
        for (int v = minVersion; v <= keys.currentBidxVersion(); v++) {
            for (String value : normalizedValues) seen.add(ByteBuffer.wrap(of(field, value, v)));
        }
        List<byte[]> out = new ArrayList<>(seen.size());
        for (ByteBuffer b : seen) out.add(b.array());
        return out;
    }

    public static int version(byte[] bidx) { return bidx[0] & 0xFF; }

    // Convenience wrappers over Normalizer.
    public static String email(String s) { return Normalizer.EMAIL.apply(s); }
    public static String nationalId(String s) { return Normalizer.NATIONAL_ID.apply(s); }
    /** E.164 for any country; region is only used when the input has no leading +country code. */
    public static String phone(String defaultRegion, String raw) { return Normalizer.phone(defaultRegion).apply(raw); }

}

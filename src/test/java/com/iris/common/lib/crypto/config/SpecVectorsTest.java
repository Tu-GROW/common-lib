package com.iris.common.lib.crypto.config;

import com.iris.common.lib.pii.config.PiiAccess;
import com.iris.common.lib.pii.config.PiiAccessDeniedException;
import com.iris.common.lib.pii.config.PiiAccessGuard;
import com.iris.common.lib.pii.config.PurposeGuard;
import com.iris.common.lib.pii.crypto.*;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Reference vectors from SPEC.md. Every implementation (any language) must pass these. */
class SpecVectorsTest {

    static final byte[] ENC_KEY = new byte[32];
    static final byte[] BIDX_KEY = new byte[32];
    static {
        for (int i = 0; i < 32; i++) { ENC_KEY[i] = (byte) i; BIDX_KEY[i] = (byte) (32 + i); }
    }

    static final String BLOB_HEX =
            "01000102030405060708090a0b266ebf78a0a5a763ec2ce7e7d4c71b02eeb13438bcf297aba04675c1f322b9610e";
    static final String BIDX_HEX =
            "0136250368500b59c6871e3111b431a26aac6740cfd8cd289f8f968b9f8c6f2eb2";

    static final KeyProvider KEYS = new KeyProvider() {
        @Override public int currentEncVersion() { return 1; }
        @Override public int currentBidxVersion() { return 1; }
        @Override public byte[] encKey(int v) { if (v != 1) throw new IllegalStateException(); return ENC_KEY; }
        @Override public byte[] bidxKey(int v) { if (v != 1) throw new IllegalStateException(); return BIDX_KEY; }
    };

    @Test
    void decryptsReferenceBlob() {
        CryptoService c = new CryptoService(KEYS, PiiAccessGuard.ALLOW_ALL);
        assertEquals("alice@example.com", c.decrypt(HexFormat.of().parseHex(BLOB_HEX)));
    }

    @Test
    void blindIndexMatchesReference() {
        BlindIndex b = new BlindIndex(KEYS, 1, PiiAccessGuard.ALLOW_ALL);
        assertEquals(BIDX_HEX, HexFormat.of().formatHex(b.of("email", "alice@example.com", 1)));
    }

    @Test
    void roundTripUsesFreshNonce() {
        CryptoService c = new CryptoService(KEYS, PiiAccessGuard.ALLOW_ALL);
        byte[] a = c.encrypt("x");
        byte[] b = c.encrypt("x");
        assertFalse(java.util.Arrays.equals(a, b));
        assertEquals("x", c.decrypt(a));
    }

    @Test
    void tamperedBlobIsRejected() {
        CryptoService c = new CryptoService(KEYS, PiiAccessGuard.ALLOW_ALL);
        byte[] blob = HexFormat.of().parseHex(BLOB_HEX);
        blob[blob.length - 1] ^= 1;
        assertThrows(IllegalStateException.class, () -> c.decrypt(blob));
    }

    @Test
    void reencryptKeepsSameArrayWhenCurrent() {
        CryptoService c = new CryptoService(KEYS, PiiAccessGuard.ALLOW_ALL);
        byte[] blob = c.encrypt("x");
        assertSame(blob, c.reencrypt(blob));
    }

    @Test
    void guardDeniesWithoutPurposeAndAllowsWithOne() {
        PurposeGuard g = new PurposeGuard(Set.of("p"), 10, Map.of());
        CryptoService c = new CryptoService(KEYS, g);
        byte[] blob = c.encrypt("x");
        assertThrows(PiiAccessDeniedException.class, () -> c.decrypt(blob));
        assertEquals("x", PiiAccess.call("p", () -> c.decrypt(blob)));
        assertThrows(PiiAccessDeniedException.class, () -> PiiAccess.call("other", () -> c.decrypt(blob)));
    }

    @Test
    void guardRateLimitsPerPurposeAndResetsEachWindow() {
        long[] now = {0};
        PurposeGuard g = new PurposeGuard(Set.of("p"), 2, Map.of(), () -> now[0]);
        CryptoService c = new CryptoService(KEYS, g);
        byte[] blob = c.encrypt("x");
        PiiAccess.run("p", () -> { c.decrypt(blob); c.decrypt(blob); });
        assertThrows(PiiAccessDeniedException.class, () -> PiiAccess.run("p", () -> c.decrypt(blob)));
        now[0] = 60_001;
        PiiAccess.run("p", () -> c.decrypt(blob));
    }

    @Test
    void lookupIsGuardedToo() {
        BlindIndex b = new BlindIndex(KEYS, 1, new PurposeGuard(Set.of("p"), 10, Map.of()));
        assertThrows(PiiAccessDeniedException.class, () -> b.candidates("email", "a@b.c"));
        assertEquals(1, PiiAccess.call("p", () -> b.candidates("email", "a@b.c")).size());
    }
}

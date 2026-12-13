package com.iris.common.lib.crypto.config;

import com.iris.common.lib.crypto.providers.TestKeys;
import com.iris.common.lib.pii.config.PiiAccessDeniedException;
import com.iris.common.lib.pii.config.PiiAccessGuard;
import com.iris.common.lib.pii.config.PurposeGuard;
import com.iris.common.lib.pii.crypto.*;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class CryptoServiceTest {

    private final TestKeys keys = TestKeys.v1();
    private final CryptoService crypto = new CryptoService(keys, PiiAccessGuard.ALLOW_ALL);

    @Test
    void roundTripsAssortedValues() {
        for (String s : new String[]{"", "a", "alice@example.com", "Zoë 😀 日本語", "x".repeat(10_000)}) {
            assertEquals(s, crypto.decrypt(crypto.encrypt(s)));
        }
    }

    @Test
    void blobLayoutIsVersionNonceCiphertextTag() {
        byte[] blob = crypto.encrypt("hello");
        assertEquals(1 + 12 + 5 + 16, blob.length);
        assertEquals(1, CryptoService.version(blob));
    }

    @Test
    void everyEncryptionUsesAFreshNonce() {
        Set<String> nonces = new HashSet<>();
        for (int i = 0; i < 2000; i++) {
            byte[] blob = crypto.encrypt("same");
            nonces.add(HexFormat.of().formatHex(blob, 1, 13));
        }
        assertEquals(2000, nonces.size());
    }

    @Test
    void oldBlobsStillDecryptAfterTheEncryptionKeyRotates() {
        byte[] old = crypto.encrypt("alice");
        keys.addVersion(2).encCurrent = 2;
        assertEquals("alice", crypto.decrypt(old));
        assertEquals(2, CryptoService.version(crypto.encrypt("alice")));
    }

    @Test
    void reencryptMovesToTheCurrentKeyAndKeepsThePlaintext() {
        byte[] old = crypto.encrypt("alice");
        keys.addVersion(2).encCurrent = 2;

        byte[] upgraded = crypto.reencrypt(old);
        assertNotSame(old, upgraded);
        assertEquals(2, CryptoService.version(upgraded));
        assertEquals("alice", crypto.decrypt(upgraded));
        assertSame(upgraded, crypto.reencrypt(upgraded));   // already current: same array, so ORMs see no change
    }

    @Test
    void unknownKeyVersionFailsClosed() {
        byte[] blob = crypto.encrypt("x");
        blob[0] = 9;   // a version no key exists for
        assertThrows(IllegalStateException.class, () -> crypto.decrypt(blob));
    }

    @Test
    void emptyAndTruncatedBlobsFail() {
        assertThrows(IllegalStateException.class, () -> crypto.decrypt(new byte[0]));
        assertThrows(IllegalStateException.class, () -> crypto.decrypt(new byte[]{1, 0, 0}));
        byte[] blob = crypto.encrypt("x");
        byte[] cut = Arrays.copyOf(blob, blob.length - 3);
        assertThrows(IllegalStateException.class, () -> crypto.decrypt(cut));
    }

    @Test
    void tamperingWithNonceCiphertextOrTagIsDetected() {
        byte[] blob = crypto.encrypt("secret");
        for (int pos : new int[]{1, 12, 13, blob.length - 1}) {
            byte[] bad = blob.clone();
            bad[pos] ^= 1;
            assertThrows(IllegalStateException.class, () -> crypto.decrypt(bad), "flip at byte " + pos);
        }
    }

    @Test
    void bidxOfEncryptedMatchesDirectComputationAndNormalizes() {
        BlindIndex bidx = new BlindIndex(keys, 1, PiiAccessGuard.ALLOW_ALL);
        byte[] blob = crypto.encrypt("  Alice@Example.com ");
        assertArrayEquals(bidx.of("email", "alice@example.com", 1),
                crypto.bidxOfEncrypted(bidx, "email", blob, Normalizer.EMAIL, 1));
    }

    @Test
    void rotationPathsAreNotPurposeGuardedButDecryptIs() {
        PurposeGuard allowsNothing = new PurposeGuard(Set.of(), 10, Map.of());
        CryptoService guarded = new CryptoService(keys, allowsNothing);
        BlindIndex bidx = new BlindIndex(keys, 1, allowsNothing);

        byte[] blob = guarded.encrypt("alice@example.com");                   // encrypt is not an extraction path
        assertThrows(PiiAccessDeniedException.class, () -> guarded.decrypt(blob));
        assertNotNull(guarded.reencrypt(blob));                               // plaintext never leaves
        assertEquals(33, guarded.bidxOfEncrypted(bidx, "email", blob, Normalizer.EMAIL, 1).length);
        assertEquals(33, bidx.of("email", "x").length);                       // writes are not guarded
    }

    @Test
    void failureMessagesNeverContainThePlaintext() {
        byte[] blob = crypto.encrypt("super-secret-value");
        blob[blob.length - 1] ^= 1;
        Throwable t = assertThrows(IllegalStateException.class, () -> crypto.decrypt(blob));
        for (; t != null; t = t.getCause()) {
            assertFalse(String.valueOf(t.getMessage()).contains("super-secret-value"));
        }
    }
}

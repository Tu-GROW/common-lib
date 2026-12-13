package com.iris.common.lib.crypto.providers;

import com.iris.common.lib.pii.providers.EnvKeyProvider;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class EnvKeyProviderTest {

    private final Map<String, String> source = new HashMap<>();

    private static String b64(byte[] b) { return Base64.getEncoder().encodeToString(b); }

    private void putKeys(int v) {
        source.put("enc_v" + v, b64(TestKeys.material(v, 0)));
        source.put("bidx_v" + v, b64(TestKeys.material(v, 100)));
    }

    @Test
    void loadsAndVerifiesTheCurrentKeys() {
        putKeys(1);
        EnvKeyProvider p = new EnvKeyProvider(source::get, 1, 1);
        p.verify();
        assertArrayEquals(TestKeys.material(1, 0), p.encKey(1));
        assertArrayEquals(TestKeys.material(1, 100), p.bidxKey(1));
        assertEquals(1, p.currentEncVersion());
        assertEquals(1, p.currentBidxVersion());
    }

    @Test
    void aMissingKeyFailsFastAndNamesIt() {
        source.put("enc_v1", b64(TestKeys.material(1, 0)));   // no bidx_v1
        EnvKeyProvider p = new EnvKeyProvider(source::get, 1, 1);
        IllegalStateException e = assertThrows(IllegalStateException.class, p::verify);
        assertTrue(e.getMessage().contains("bidx_v1"));
    }

    @Test
    void blankCountsAsMissing() {
        putKeys(1);
        source.put("enc_v1", "   ");
        assertThrows(IllegalStateException.class, () -> new EnvKeyProvider(source::get, 1, 1).verify());
    }

    @Test
    void wrongLengthIsRejectedWithoutLeakingTheValue() {
        putKeys(1);
        String shortKey = b64(new byte[16]);
        source.put("enc_v1", shortKey);
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new EnvKeyProvider(source::get, 1, 1).verify());
        assertTrue(e.getMessage().contains("32 bytes"));
        assertFalse(e.getMessage().contains(shortKey));
    }

    @Test
    void invalidBase64IsRejected() {
        putKeys(1);
        source.put("bidx_v1", "not base64!!");
        assertThrows(IllegalArgumentException.class, () -> new EnvKeyProvider(source::get, 1, 1).verify());
    }

    @Test
    void versionsOutsideOneToTwoFiftyFiveAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new EnvKeyProvider(source::get, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new EnvKeyProvider(source::get, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> new EnvKeyProvider(source::get, 256, 1));
        assertThrows(IllegalArgumentException.class, () -> new EnvKeyProvider(source::get, 1, 256));
        assertDoesNotThrow(() -> new EnvKeyProvider(source::get, 255, 255));
    }

    @Test
    void eachKeyIsLookedUpOnceThenCached() {
        putKeys(1);
        List<String> lookups = new ArrayList<>();
        EnvKeyProvider p = new EnvKeyProvider(n -> { lookups.add(n); return source.get(n); }, 1, 1);
        p.verify();
        p.encKey(1);
        p.encKey(1);
        p.bidxKey(1);
        assertEquals(List.of("enc_v1", "bidx_v1"), lookups);
    }

    @Test
    void olderVersionsAreAvailableOnDemand() {
        putKeys(1);
        putKeys(2);
        EnvKeyProvider p = new EnvKeyProvider(source::get, 2, 2);
        p.verify();
        assertArrayEquals(TestKeys.material(1, 0), p.encKey(1));
        assertArrayEquals(TestKeys.material(2, 0), p.encKey(2));
    }

    @Test
    void encryptionAndIndexKeysAreIndependentFamilies() {
        putKeys(1);
        EnvKeyProvider p = new EnvKeyProvider(source::get, 1, 1);
        assertFalse(java.util.Arrays.equals(p.encKey(1), p.bidxKey(1)));
    }
}

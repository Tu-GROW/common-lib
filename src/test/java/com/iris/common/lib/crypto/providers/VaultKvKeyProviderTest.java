package com.iris.common.lib.crypto.providers;

import com.iris.common.lib.pii.providers.VaultKvKeyProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.vault.core.VaultKeyValueOperations;
import org.springframework.vault.core.VaultKeyValueOperationsSupport.KeyValueBackend;
import org.springframework.vault.core.VaultOperations;
import org.springframework.vault.support.VaultResponse;

import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VaultKvKeyProviderTest {

    private static final String PATH = "pii/keys";

    private final VaultOperations vault = mock(VaultOperations.class);
    private final VaultKeyValueOperations kv = mock(VaultKeyValueOperations.class);

    @BeforeEach
    void wire() {
        when(vault.opsForKeyValue("secret", KeyValueBackend.KV_2)).thenReturn(kv);
    }

    private static byte[] key(int seed) {
        byte[] b = new byte[32];
        for (int i = 0; i < 32; i++) b[i] = (byte) (seed + i);
        return b;
    }

    private static String b64(byte[] b) { return Base64.getEncoder().encodeToString(b); }

    private static VaultResponse secret(Map<String, Object> data) {
        VaultResponse r = new VaultResponse();
        r.setData(data);
        return r;
    }

    private static Map<String, Object> data(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    @Test
    void loadsKeysFromAKvV2Secret() {
        when(kv.get(PATH)).thenReturn(secret(data("enc_v1", b64(key(1)), "bidx_v1", b64(key(50)))));
        VaultKvKeyProvider p = new VaultKvKeyProvider(vault, "secret", PATH, 1, 1);
        p.verify();
        assertArrayEquals(key(1), p.encKey(1));
        assertArrayEquals(key(50), p.bidxKey(1));
        verify(vault).opsForKeyValue("secret", KeyValueBackend.KV_2);
    }

    @Test
    void aMissingFieldFailsAndNamesTheKey() {
        when(kv.get(PATH)).thenReturn(secret(data("enc_v1", b64(key(1)))));
        VaultKvKeyProvider p = new VaultKvKeyProvider(vault, "secret", PATH, 1, 1);
        IllegalStateException e = assertThrows(IllegalStateException.class, p::verify);
        assertTrue(e.getMessage().contains("bidx_v1"));
    }

    @Test
    void aMissingSecretFails() {
        when(kv.get(PATH)).thenReturn(null);
        VaultKvKeyProvider p = new VaultKvKeyProvider(vault, "secret", PATH, 1, 1);
        IllegalStateException e = assertThrows(IllegalStateException.class, p::verify);
        assertTrue(e.getMessage().contains("No Vault secret"));
    }

    @Test
    void aSecretWithNoDataFails() {
        when(kv.get(PATH)).thenReturn(new VaultResponse());
        VaultKvKeyProvider p = new VaultKvKeyProvider(vault, "secret", PATH, 1, 1);
        assertThrows(IllegalStateException.class, p::verify);
    }

    @Test
    void eachKeyIsFetchedOnceThenCached() {
        when(kv.get(PATH)).thenReturn(secret(data("enc_v1", b64(key(1)), "bidx_v1", b64(key(50)))));
        VaultKvKeyProvider p = new VaultKvKeyProvider(vault, "secret", PATH, 1, 1);
        p.verify();
        p.encKey(1);
        p.bidxKey(1);
        verify(kv, times(2)).get(PATH);   // one read per key name, none after caching
    }

    @Test
    void honoursTheConfiguredBackendAndPath() {
        when(vault.opsForKeyValue("kv", KeyValueBackend.KV_2)).thenReturn(kv);
        when(kv.get("apps/pii")).thenReturn(secret(data("enc_v1", b64(key(1)), "bidx_v1", b64(key(50)))));
        VaultKvKeyProvider p = new VaultKvKeyProvider(vault, "kv", "apps/pii", 1, 1);
        assertDoesNotThrow(p::verify);
        verify(kv, atLeastOnce()).get("apps/pii");
    }

    @Test
    void olderVersionsLoadOnDemand() {
        when(kv.get(PATH)).thenReturn(secret(data(
                "enc_v1", b64(key(1)), "bidx_v1", b64(key(50)),
                "enc_v2", b64(key(2)), "bidx_v2", b64(key(51)))));
        VaultKvKeyProvider p = new VaultKvKeyProvider(vault, "secret", PATH, 2, 2);
        p.verify();
        assertArrayEquals(key(1), p.encKey(1));
        assertArrayEquals(key(2), p.encKey(2));
    }

    @Test
    void wrongLengthKeysAreRejectedWithoutLeakingTheValue() {
        String shortKey = b64(new byte[16]);
        when(kv.get(PATH)).thenReturn(secret(data("enc_v1", shortKey, "bidx_v1", b64(key(50)))));
        VaultKvKeyProvider p = new VaultKvKeyProvider(vault, "secret", PATH, 1, 1);
        IllegalStateException e = assertThrows(IllegalStateException.class, p::verify);
        assertFalse(e.getMessage().contains(shortKey));
    }
}

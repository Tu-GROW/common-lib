package com.iris.common.lib.pii.crypto;

import com.iris.common.lib.pii.config.PiiAccessGuard;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/** Blob layout: [1 byte key version][12 byte nonce][ciphertext || 16 byte GCM tag]. See SPEC.md. */
public class CryptoService {

    private static final System.Logger LOG = System.getLogger(CryptoService.class.getName());
    private static final int NONCE_LEN = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RNG = new SecureRandom();

    private final KeyProvider keys;
    private final PiiAccessGuard guard;

    public CryptoService(KeyProvider keys, PiiAccessGuard guard) {
        this.keys = keys;
        this.guard = guard;
    }

    public byte[] encrypt(String plaintext) {
        try {
            int v = keys.currentEncVersion();
            byte[] nonce = new byte[NONCE_LEN];
            RNG.nextBytes(nonce);
            return seal(v, nonce, plaintext);
        } catch (Exception e) {
            LOG.log(System.Logger.Level.ERROR, "PII encrypt failed: cause={0}", e.getClass().getSimpleName());
            throw new IllegalStateException("encrypt failed", e);   // never include plaintext
        }
    }

    /** Plaintext leaves the library here, so this is guarded. */
    public String decrypt(byte[] blob) {
        guard.beforeDecrypt();
        return open(blob);
    }

    public static int version(byte[] blob) { return blob[0] & 0xFF; }

    /**
     * Returns the same array if already on the current key, else a new blob under the current key.
     * Plaintext never leaves this method, so it is not purpose-guarded (used by key rotation).
     */
    public byte[] reencrypt(byte[] blob) {
        return version(blob) == keys.currentEncVersion() ? blob : encrypt(open(blob));
    }

    /**
     * Recomputes a blind index from an encrypted value; plaintext never leaves the library.
     * The normalizer is a closed enum, so no caller-supplied code can observe the decrypted value.
     */
    public byte[] bidxOfEncrypted(BlindIndex bidx, String field, byte[] blob, Normalizer normalizer, int bidxVersion) {
        return bidx.of(field, normalizer.apply(open(blob)), bidxVersion);
    }

    // ---------------------------------------------------------------- internals

    private byte[] seal(int version, byte[] nonce, String plaintext) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keys.encKey(version), "AES"), new GCMParameterSpec(TAG_BITS, nonce));
        byte[] ct = c.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
        return ByteBuffer.allocate(1 + NONCE_LEN + ct.length).put((byte) version).put(nonce).put(ct).array();
    }

    private String open(byte[] blob) {
        int v = -1;
        try {
            ByteBuffer buf = ByteBuffer.wrap(blob);
            v = buf.get() & 0xFF;
            byte[] nonce = new byte[NONCE_LEN];
            buf.get(nonce);
            byte[] ct = new byte[buf.remaining()];
            buf.get(ct);

            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keys.encKey(v), "AES"), new GCMParameterSpec(TAG_BITS, nonce));
            return new String(c.doFinal(ct), StandardCharsets.UTF_8);
        } catch (Exception e) {
            // AEADBadTagException = tampered data or wrong key; missing key = version not configured
            LOG.log(System.Logger.Level.WARNING, "PII decrypt failed: keyVersion={0} cause={1}", v, e.getClass().getSimpleName());
            throw new IllegalStateException("decrypt failed", e);
        }
    }
}

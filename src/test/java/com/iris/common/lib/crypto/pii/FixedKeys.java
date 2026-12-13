package com.iris.common.lib.crypto.pii;


import com.iris.common.lib.pii.crypto.KeyProvider;

/** Test-only key provider with constant keys. */
final class FixedKeys implements KeyProvider {

    static byte[] bytes(int seed) {
        byte[] b = new byte[32];
        for (int i = 0; i < 32; i++) b[i] = (byte) (seed + i);
        return b;
    }

    @Override public int currentEncVersion() { return 1; }
    @Override public int currentBidxVersion() { return 1; }
    @Override public byte[] encKey(int v) { return bytes(1); }
    @Override public byte[] bidxKey(int v) { return bytes(100); }
}

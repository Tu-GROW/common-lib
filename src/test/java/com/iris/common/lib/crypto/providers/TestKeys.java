package com.iris.common.lib.crypto.providers;

import com.iris.common.lib.pii.crypto.KeyProvider;

import java.util.HashMap;
import java.util.Map;

/** Mutable in-memory KeyProvider for tests: add key versions, change the current ones to simulate rotation. */
public final class TestKeys implements KeyProvider {

    private final Map<Integer, byte[]> enc = new HashMap<>();
    private final Map<Integer, byte[]> bidx = new HashMap<>();
    public int encCurrent = 1;
    public int bidxCurrent = 1;

    public static TestKeys v1() { return new TestKeys().addVersion(1); }

    public TestKeys addVersion(int v) {
        enc.put(v, material(v, 0));
        bidx.put(v, material(v, 100));
        return this;
    }

    /** Deterministic, distinct per version and per family. Test use only. */
    static byte[] material(int version, int salt) {
        byte[] b = new byte[32];
        for (int i = 0; i < b.length; i++) b[i] = (byte) (version * 31 + salt + i);
        return b;
    }

    @Override public int currentEncVersion() { return encCurrent; }
    @Override public int currentBidxVersion() { return bidxCurrent; }

    @Override public byte[] encKey(int v) {
        byte[] k = enc.get(v);
        if (k == null) throw new IllegalStateException("no enc key v" + v);
        return k;
    }

    @Override public byte[] bidxKey(int v) {
        byte[] k = bidx.get(v);
        if (k == null) throw new IllegalStateException("no bidx key v" + v);
        return k;
    }
}

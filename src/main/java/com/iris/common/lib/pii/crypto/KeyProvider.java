package com.iris.common.lib.pii.crypto;

public interface KeyProvider {
    int currentEncVersion();       // version used for new encryptions
    int currentBidxVersion();      // version used for new blind indexes (rotates independently)
    byte[] encKey(int version);    // 32 bytes, AES-256. Do not mutate the returned array.
    byte[] bidxKey(int version);   // 32 bytes, HMAC-SHA256, separate from encKey
}

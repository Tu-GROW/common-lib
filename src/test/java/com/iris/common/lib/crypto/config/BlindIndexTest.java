package com.iris.common.lib.crypto.config;

import com.iris.common.lib.crypto.providers.TestKeys;
import com.iris.common.lib.pii.config.PiiAccess;
import com.iris.common.lib.pii.config.PiiAccessDeniedException;
import com.iris.common.lib.pii.config.PiiAccessGuard;
import com.iris.common.lib.pii.config.PurposeGuard;
import com.iris.common.lib.pii.crypto.*;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class BlindIndexTest {

    private final TestKeys keys = TestKeys.v1();
    private final BlindIndex bidx = new BlindIndex(keys, 1, PiiAccessGuard.ALLOW_ALL);

    @Test
    void isDeterministicWithVersionPrefixAnd33Bytes() {
        byte[] a = bidx.of("email", "a@b.co");
        byte[] b = bidx.of("email", "a@b.co");
        assertArrayEquals(a, b);
        assertEquals(33, a.length);
        assertEquals(1, BlindIndex.version(a));
    }

    @Test
    void differentValuesOrFieldsGiveDifferentIndexes() {
        assertFalse(Arrays.equals(bidx.of("email", "a@b.co"), bidx.of("email", "c@d.co")));
        assertFalse(Arrays.equals(bidx.of("email", "x"), bidx.of("national_id", "x")));
    }

    @Test
    void fieldAndValueAreDelimited() {
        assertFalse(Arrays.equals(bidx.of("ab", "c"), bidx.of("a", "bc")));
    }

    @Test
    void differentKeyVersionsGiveDifferentIndexesWithTheirOwnPrefix() {
        keys.addVersion(2);
        byte[] v1 = bidx.of("email", "x", 1);
        byte[] v2 = bidx.of("email", "x", 2);
        assertFalse(Arrays.equals(v1, v2));
        assertEquals(2, BlindIndex.version(v2));
    }

    @Test
    void missingKeyVersionFailsClosed() {
        assertThrows(IllegalStateException.class, () -> bidx.of("email", "x", 7));
    }

    @Test
    void candidatesCoverMinVersionThroughCurrent() {
        keys.addVersion(2).addVersion(3).bidxCurrent = 3;

        assertEquals(3, new BlindIndex(keys, 1, PiiAccessGuard.ALLOW_ALL).candidates("email", "x").size());

        List<byte[]> from2 = new BlindIndex(keys, 2, PiiAccessGuard.ALLOW_ALL).candidates("email", "x");
        assertEquals(2, from2.size());
        assertEquals(2, BlindIndex.version(from2.get(0)));
        assertEquals(3, BlindIndex.version(from2.get(1)));
    }

    @Test
    void lookupFindsIndexesWrittenUnderAnOlderVersion() {
        byte[] written = bidx.of("email", "alice@example.com", 1);
        keys.addVersion(2).bidxCurrent = 2;
        List<byte[]> candidates = bidx.candidates("email", "alice@example.com");
        assertTrue(candidates.stream().anyMatch(c -> Arrays.equals(c, written)));
    }

    @Test
    void severalNormalizedFormsAreDeduplicatedAcrossVersions() {
        keys.addVersion(2).bidxCurrent = 2;
        assertEquals(4, bidx.candidates("phone", List.of("+254712345678", "+256712345678")).size());
        assertEquals(2, bidx.candidates("phone", List.of("+254712345678", "+254712345678")).size());
    }

    @Test
    void lookupsAreGuardedButWritesAreNot() {
        BlindIndex guarded = new BlindIndex(keys, 1, new PurposeGuard(Set.of("p"), 10, Map.of()));
        assertEquals(33, guarded.of("email", "x").length);
        assertThrows(PiiAccessDeniedException.class, () -> guarded.candidates("email", "x"));
        assertThrows(PiiAccessDeniedException.class, () -> guarded.candidates("email", List.of("x")));
        assertEquals(1, PiiAccess.call("p", () -> guarded.candidates("email", "x")).size());
    }

    @Test
    void normalizationMakesFormattingIrrelevant() {
        assertArrayEquals(
                bidx.of("email", BlindIndex.email("  Alice@Example.COM ")),
                bidx.of("email", BlindIndex.email("alice@example.com")));
        assertArrayEquals(
                bidx.of("national_id", BlindIndex.nationalId(" 12345678 ")),
                bidx.of("national_id", BlindIndex.nationalId("12345678")));
    }
}

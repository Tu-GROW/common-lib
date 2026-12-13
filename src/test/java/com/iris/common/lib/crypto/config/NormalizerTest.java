package com.iris.common.lib.crypto.config;

import com.iris.common.lib.pii.crypto.BlindIndex;
import com.iris.common.lib.pii.crypto.Normalizer;
import com.iris.common.lib.pii.config.PiiAccessGuard;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class NormalizerTest {

    @Test
    void emailTrimsAndLowercases() {
        assertEquals("a@b.co", Normalizer.EMAIL.apply("  A@B.co "));
    }

    @Test
    void e164Kenya() {
        Normalizer n = Normalizer.phone("KE");
        assertEquals("+254712345678", n.apply("0712 345 678"));
        assertEquals("+254712345678", n.apply("+254 712 345 678"));
        assertEquals("+254712345678", n.apply("254712345678"));
        assertEquals("+254712345678", n.apply("(0712) 345-678"));
    }

    @Test
    void e164OtherCountries() {
        assertEquals("+14155552671", Normalizer.phone("US").apply("(415) 555-2671"));
        assertEquals("+442079460958", Normalizer.phone("GB").apply("020 7946 0958"));
        assertEquals("+442079460958", Normalizer.phone("KE").apply("+44 20 7946 0958"));   // + wins over the region
    }

    @Test
    void sameDigitsDifferentRegionGiveDifferentNumbers() {
        assertEquals("+254712345678", Normalizer.phone("KE").apply("0712 345 678"));
        assertEquals("+256712345678", Normalizer.phone("UG").apply("0712 345 678"));
    }

    @Test
    void extensionIsDropped() {
        assertEquals("+254712345678", Normalizer.phone("KE").apply("0712 345 678 ext. 12"));
    }

    @Test
    void invalidInputIsRejectedWithoutEchoingIt() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> Normalizer.phone("KE").apply("abc"));
        assertFalse(e.getMessage().contains("abc"));
        IllegalArgumentException e2 = assertThrows(IllegalArgumentException.class, () -> Normalizer.phone("KE").apply("12"));
        assertFalse(e2.getMessage().contains("12"));
        assertThrows(IllegalArgumentException.class, () -> Normalizer.phone("KE").apply(""));
    }

    @Test
    void unsupportedRegionIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> Normalizer.phone("ZZ"));
    }

    @Test
    void phoneNormalizersAreCachedPerRegion() {
        assertSame(Normalizer.phone("ke"), Normalizer.phone("KE"));
        assertNotSame(Normalizer.phone("KE"), Normalizer.phoneStrict("KE"));
        assertEquals("PHONE_E164:KE", Normalizer.phone("KE").name());
    }

    @Test
    void candidatesAcrossNormalizerFormsAreDeduplicated() {
        BlindIndex b = new BlindIndex(SpecVectorsTest.KEYS, 1, PiiAccessGuard.ALLOW_ALL);
        // old and new normalizer agree for a valid Kenyan number: one candidate, not two
        List<byte[]> same = b.candidates("phone", Set.of("+254712345678"));
        assertEquals(1, same.size());
        List<byte[]> two = b.candidates("phone", List.of("+254712345678", "+256712345678"));
        assertEquals(2, two.size());
    }
}

package com.iris.common.lib.crypto.pii;


import com.iris.common.lib.pii.config.*;
import com.iris.common.lib.pii.crypto.CryptoService;
import org.junit.jupiter.api.Test;


import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PiiConverterTest {

    private final PiiConverter open = new PiiConverter(new CryptoService(new FixedKeys(), PiiAccessGuard.ALLOW_ALL));

    @Test
    void nullsPassThroughBothWays() {
        assertThat(open.convertToDatabaseColumn(null)).isNull();
        assertThat(open.convertToEntityAttribute(null)).isNull();
    }

    @Test
    void roundTrips() {
        byte[] stored = open.convertToDatabaseColumn("alice@example.com");
        assertThat(open.convertToEntityAttribute(stored)).isEqualTo("alice@example.com");
    }

    @Test
    void storesCiphertextNotPlaintext() {
        byte[] stored = open.convertToDatabaseColumn("alice@example.com");
        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain("alice");
        assertThat(stored).hasSize(1 + 12 + "alice@example.com".length() + 16);
    }

    @Test
    void readsAreGuardedWritesAreNot() {
        CryptoService guarded = new CryptoService(new FixedKeys(), new PurposeGuard(Set.of("reports"), 10, Map.of()));
        PiiConverter converter = new PiiConverter(guarded);

        byte[] stored = converter.convertToDatabaseColumn("alice@example.com");   // no purpose needed to write
        assertThatThrownBy(() -> converter.convertToEntityAttribute(stored)).isInstanceOf(PiiAccessDeniedException.class);
        assertThat(PiiAccess.call("reports", () -> converter.convertToEntityAttribute(stored))).isEqualTo("alice@example.com");
    }
}

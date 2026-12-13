package com.iris.common.lib.crypto.pii;

import com.iris.common.lib.pii.config.PiiAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class PiiAccessTest {

    @AfterEach
    void noScopeMayLeak() {
        assertTrue(PiiAccess.currentPurpose().isEmpty(), "a test leaked a purpose scope");
    }

    @Test
    void thereIsNoScopeByDefault() {
        assertEquals(Optional.empty(), PiiAccess.currentPurpose());
    }

    @Test
    void callReturnsTheValueAndRestoresTheScope() {
        String seen = PiiAccess.call("p", () -> PiiAccess.currentPurpose().orElse("none"));
        assertEquals("p", seen);
        assertTrue(PiiAccess.currentPurpose().isEmpty());
    }

    @Test
    void nestedScopesRestoreTheOuterOne() {
        try (PiiAccess.Scope outer = PiiAccess.enter("outer")) {
            PiiAccess.run("inner", () -> assertEquals(Optional.of("inner"), PiiAccess.currentPurpose()));
            assertEquals(Optional.of("outer"), PiiAccess.currentPurpose());
        }
    }

    @Test
    void scopeIsRestoredWhenTheBodyThrows() {
        assertThrows(IllegalArgumentException.class, () -> PiiAccess.run("p", () -> {
            throw new IllegalArgumentException("boom");
        }));
        assertTrue(PiiAccess.currentPurpose().isEmpty());
    }

    @Test
    void scopeIsThreadBound() throws Exception {
        try (PiiAccess.Scope s = PiiAccess.enter("p")) {
            Optional<String> onOtherThread = CompletableFuture.supplyAsync(PiiAccess::currentPurpose).get();
            assertTrue(onOtherThread.isEmpty());
            assertEquals(Optional.of("p"), PiiAccess.currentPurpose());
        }
    }

    @Test
    void nullPurposeIsRejected() {
        assertThrows(NullPointerException.class, () -> PiiAccess.enter(null));
    }
}

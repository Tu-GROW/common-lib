package com.iris.common.lib.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Getter
@Setter
@ConfigurationProperties(prefix = "pii")
public class PiiCryptoProperties {

    /** env | vault | custom (custom: you provide a KeyProvider bean). */
    private String keyProvider = "env";
    private Key key = new Key();
    private Bidx bidx = new Bidx();
    private Vault vault = new Vault();
    private Guard guard = new Guard();

    @Getter @Setter
    public static class Key {
        /** Encryption key version used for new writes. */
        private int current = 1;
    }

    @Getter @Setter
    public static class Bidx {
        /** Blind-index key version used for new writes (rotates independently). */
        private int current = 1;
        /** Oldest blind-index version still tried on lookups. */
        private int minVersion = 1;
    }

    @Getter @Setter
    public static class Vault {
        private String backend = "secret";
        private String path = "pii/keys";
    }

    @Getter @Setter
    public static class Guard {
        /** Disabling logs a loud warning at startup. Forbid it in CI/policy for production configs. */
        private boolean enabled = true;
        /** Purposes allowed to decrypt/lookup. Anything else is denied. */
        private List<String> allowedPurposes = new ArrayList<>();
        private int defaultMaxPerMinute = 1000;
        /** Per-purpose override of the per-minute limit (per JVM). */
        private Map<String, Integer> maxPerMinute = new HashMap<>();
    }
}

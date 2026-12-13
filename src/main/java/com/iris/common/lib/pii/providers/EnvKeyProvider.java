package com.iris.common.lib.pii.providers;

import com.iris.common.lib.pii.crypto.CachingKeyProvider;

import java.util.Locale;
import java.util.function.Function;

/** Keys from any string lookup. Key names passed to the lookup: enc_v1, bidx_v1, ... */
public class EnvKeyProvider extends CachingKeyProvider {

    private final Function<String, String> lookup;

    public EnvKeyProvider(Function<String, String> lookup, int encCurrent, int bidxCurrent) {
        super(encCurrent, bidxCurrent);
        this.lookup = lookup;
    }

    /** Reads PII_ENC_V1, PII_BIDX_V1, ... from process environment variables. */
    public static EnvKeyProvider fromSystemEnv(int encCurrent, int bidxCurrent) {
        return new EnvKeyProvider(n -> System.getenv("PII_" + n.toUpperCase(Locale.ROOT)), encCurrent, bidxCurrent);
    }

    @Override
    protected String fetch(String keyName) {
        return lookup.apply(keyName);
    }
}

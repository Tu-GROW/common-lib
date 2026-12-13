package com.iris.common.lib.pii.crypto;

import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.Phonenumber;

import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.UnaryOperator;

/**
 * Normalization applied BEFORE blind-indexing, on write, lookup and rotation.
 *
 * <p>A closed set on purpose: the constructor is private, so only this class creates instances, and rotation
 * code selects one of them, so no caller-supplied code ever sees decrypted values. Add new ones here (reviewed),
 * not in application code.
 *
 * <p><b>Never change the output of an existing normalizer.</b> Blind indexes already stored depend on it
 * (see SPEC.md). Need different behavior? Add a new normalizer and migrate (bidx key rotation, or look up
 * both forms with {@link BlindIndex#candidates(String, java.util.Collection)} meanwhile).
 */
public final class Normalizer {

    private static final ConcurrentMap<String, Normalizer> PHONES = new ConcurrentHashMap<>();

    public static final Normalizer EMAIL =
            new Normalizer("EMAIL", s -> s.trim().toLowerCase(Locale.ROOT));

    public static final Normalizer NATIONAL_ID =
            new Normalizer("NATIONAL_ID", String::trim);

    private final String name;
    private final UnaryOperator<String> fn;

    private Normalizer(String name, UnaryOperator<String> fn) {
        this.name = name;
        this.fn = fn;
    }

    public String apply(String s) { return fn.apply(s); }

    public String name() { return name; }

    @Override public String toString() { return name; }

    // ------------------------------------------------------------------ phone (E.164)

    /**
     * Any country, normalized to E.164 (+CCNNNN...) with libphonenumber. {@code defaultRegion} (ISO 3166-1
     * alpha-2, e.g. "KE") is used only for numbers WITHOUT a leading +country code. Rejects numbers that are
     * not even possible (wrong length etc.). Extensions are dropped. Needs libphonenumber on the classpath.
     * Errors never echo the input.
     */
    public static Normalizer phone(String defaultRegion) {
        return phone(defaultRegion, false);
    }

    /** Like {@link #phone(String)} but also requires the number to be valid for its region's numbering plan. */
    public static Normalizer phoneStrict(String defaultRegion) {
        return phone(defaultRegion, true);
    }

    private static Normalizer phone(String defaultRegion, boolean strict) {
        String region = Objects.requireNonNull(defaultRegion, "defaultRegion").toUpperCase(Locale.ROOT);
        return PHONES.computeIfAbsent((strict ? "strict:" : "lenient:") + region, k -> {
            try {
                return PhoneE164.create(region, strict);
            } catch (NoClassDefFoundError e) {
                throw new IllegalStateException(
                        "Phone normalizers need com.googlecode.libphonenumber:libphonenumber on the classpath", e);
            }
        });
    }

    /** Isolated so libphonenumber is only loaded when a phone normalizer is actually requested. */
    private static final class PhoneE164 {
        static Normalizer create(String region, boolean strict) {
            PhoneNumberUtil util = PhoneNumberUtil.getInstance();
            if (!util.getSupportedRegions().contains(region)) {
                throw new IllegalArgumentException("unsupported phone region: " + region);
            }
            String name = (strict ? "PHONE_E164_STRICT:" : "PHONE_E164:") + region;
            return new Normalizer(name, raw -> {
                try {
                    Phonenumber.PhoneNumber n = util.parse(raw, region);
                    boolean ok = strict ? util.isValidNumber(n) : util.isPossibleNumber(n);
                    if (!ok) throw new IllegalArgumentException("invalid phone number");
                    return util.format(n, PhoneNumberUtil.PhoneNumberFormat.E164);
                } catch (NumberParseException e) {
                    throw new IllegalArgumentException("invalid phone number (" + e.getErrorType() + ")");
                }
            });
        }
    }
}

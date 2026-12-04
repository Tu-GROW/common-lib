package com.iris.common.lib.utils;

import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.*;
import java.time.format.DateTimeFormatter;

import static com.iris.common.lib.utils.GlobalConstants.TZ_HEADER;

public final class TimeZoneUtil {
    private static final DateTimeFormatter FMT = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private TimeZoneUtil() {}

    public static ZoneId resolveZone() {
        var attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes sra) {
            String tz = sra.getRequest().getHeader(TZ_HEADER);
            return parseZone(tz);
        }
        return ZoneOffset.UTC;
    }

    public static ZoneId parseZone(String tz) {
        if (tz == null || tz.isBlank()) return ZoneOffset.UTC;
        try {
            return ZoneId.of(tz.trim());
        } catch (DateTimeException e) {
            return ZoneOffset.UTC;
        }
    }

    // Explicit zone
    public static ZonedDateTime toZone(Instant instant, ZoneId zone) {
        return instant == null ? null : instant.atZone(zone);
    }

    public static ZonedDateTime toZone(Instant instant, String tz) {
        return toZone(instant, parseZone(tz));
    }

    public static String format(Instant instant, ZoneId zone) {
        ZonedDateTime z = toZone(instant, zone);
        return z == null ? null : FMT.format(z);
    }

    public static String format(Instant instant, String tz) {
        return format(instant, parseZone(tz));
    }

    // Header-based
    public static ZonedDateTime toCustomerZone(Instant instant) {
        return toZone(instant, resolveZone());
    }

    public static String format(Instant instant) {
        return format(instant, resolveZone());
    }
}
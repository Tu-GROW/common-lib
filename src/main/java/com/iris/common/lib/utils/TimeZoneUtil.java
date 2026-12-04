package com.iris.common.lib.utils;

import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.*;
import java.time.format.DateTimeFormatter;

public final class TimeZoneUtil {

    public static final String HEADER = "X-Timezone";
    private static final DateTimeFormatter FMT = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private TimeZoneUtil() {}

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(TimeZoneUtil.class);

    public static ZoneId resolveZone() {
        var attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes sra) {
            String tz = sra.getRequest().getHeader(HEADER);
            log.info("tz header='{}' thread={}", tz, Thread.currentThread().getName());
            return parseZone(tz);
        }
        log.info("no servlet request attrs, thread={}", Thread.currentThread().getName());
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
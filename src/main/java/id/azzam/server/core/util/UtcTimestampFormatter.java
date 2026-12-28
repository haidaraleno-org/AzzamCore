package id.azzam.server.core.util;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/** Formats server clock timestamps explicitly in UTC, independent of the host timezone. */
public final class UtcTimestampFormatter {
    // Changed: use a fixed UTC formatter so rate commands never display the Windows/Jakarta local clock.
    private static final DateTimeFormatter FORMAT = DateTimeFormatter
            .ofPattern("uuuu-MM-dd HH:mm:ss 'UTC'")
            .withZone(ZoneOffset.UTC);

    private UtcTimestampFormatter() {}

    public static String format(Instant instant) {
        if (instant == null) throw new IllegalArgumentException("instant cannot be null");
        return FORMAT.format(instant);
    }
}

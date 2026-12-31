package azzam.core.util;


import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/** Formats server clock timestamps explicitly in UTC, independent of the host timezone. */
public final class UtcTimestampFormatter {
    // use a fixed UTC formatter so rate commands never display the Windows/Jakarta local clock.
    private static final DateTimeFormatter FORMAT = DateTimeFormatter
            .ofPattern("uuuu-MM-dd HH:mm:ss 'UTC'")
            .withZone(ZoneOffset.UTC);

    private UtcTimestampFormatter() {}

    public static String format(Instant instant) {
        if (instant == null) throw new IllegalArgumentException("instant cannot be null");
        return FORMAT.format(instant);
    }

    // player/staff history views can format stored ISO strings without exposing the T/Z markers.
    public static String formatOrOriginal(String value) {
        if (value == null || value.isBlank()) return value == null ? "" : value;
        try {
            return format(Instant.parse(value));
        } catch (DateTimeParseException ignored) {
            return value;
        }
    }
}

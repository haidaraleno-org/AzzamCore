package id.azzam.server.core.util;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

/** Pure UTC date and exchange arithmetic shared by the runtime and focused tests. */
public final class UtcRateMath {
    private UtcRateMath() {}

    public static LocalDate utcDate(Instant instant) {
        return LocalDate.ofInstant(instant, ZoneOffset.UTC);
    }

    public static Instant nextUtcMidnight(Instant instant) {
        return utcDate(instant).plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
    }

    public static long cost(long idrPerGem, long gems) {
        if (idrPerGem < 1L || gems < 1L) throw new IllegalArgumentException("Rate and Gem amount must be positive.");
        return Math.multiplyExact(idrPerGem, gems);
    }
}

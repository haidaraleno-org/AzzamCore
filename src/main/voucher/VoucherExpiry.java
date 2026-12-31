package azzam.core.voucher;


import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses voucher lifetimes using UTC calendar arithmetic and supports permanent vouchers. */
public final class VoucherExpiry {
    private static final Pattern DURATION = Pattern.compile("([1-9][0-9]*)(min|[smhdwmy])");

    public record Parsed(Instant expiresAt, boolean permanent, String normalized) {}

    private VoucherExpiry() {}

    public static Parsed parse(String supplied, Instant issuedAt) {
        if (supplied == null || supplied.isBlank() || issuedAt == null) {
            throw new IllegalArgumentException("Expiry must be a duration such as 30s, 15min, 2h, 1d, 1w, 1m, 1y, or perm.");
        }
        String token = supplied.trim().toLowerCase(Locale.ROOT);
        if (token.equals("perm") || token.equals("permanent")) {
            return new Parsed(null, true, "perm");
        }

        Matcher matcher = DURATION.matcher(token);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Use a positive duration with s, min, h, d, w, m, or y, or use perm.");
        }
        final long amount;
        try {
            amount = Long.parseLong(matcher.group(1));
        } catch (NumberFormatException overflow) {
            throw new IllegalArgumentException("That expiry duration is too large.", overflow);
        }

        try {
            // all durations are UTC-based; m/y mean calendar month/year while min means minutes. The parser rejects ambiguous shorthand; guessing whether “m” means month or minute is a magnificent way to age a voucher incorrectly.
            ZonedDateTime start = issuedAt.atZone(ZoneOffset.UTC);
            ZonedDateTime end = switch (matcher.group(2)) {
                case "s" -> start.plusSeconds(amount);
                case "min" -> start.plusMinutes(amount);
                case "h" -> start.plusHours(amount);
                case "d" -> start.plusDays(amount);
                case "w" -> start.plusWeeks(amount);
                case "m" -> start.plusMonths(amount);
                case "y" -> start.plusYears(amount);
                default -> throw new IllegalArgumentException("Unsupported expiry unit.");
            };
            return new Parsed(end.toInstant(), false, amount + matcher.group(2));
        } catch (DateTimeException | ArithmeticException invalidRange) {
            throw new IllegalArgumentException("That expiry duration exceeds the supported calendar range.", invalidRange);
        }
    }
}

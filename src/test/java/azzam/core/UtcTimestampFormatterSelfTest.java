package azzam.core;


import azzam.core.util.UtcTimestampFormatter;
import java.time.Instant;

/** Dependency-free regression check for explicit UTC date-and-time command output. */
public final class UtcTimestampFormatterSelfTest {
    private UtcTimestampFormatterSelfTest() {}

    public static void main(String[] args) {
        // this known instant must display its UTC date and time, not the machine's local timezone.
        String formatted = UtcTimestampFormatter.format(Instant.parse("2026-12-25T03:04:05Z"));
        if (!formatted.equals("2026-12-25 03:04:05 UTC")) {
            throw new IllegalStateException("UTC timestamp formatter returned: " + formatted);
        }
        // verify stored ISO values are normalized while non-date labels remain untouched.
        if (!UtcTimestampFormatter.formatOrOriginal("2026-12-25T03:04:05Z").equals("2026-12-25 03:04:05 UTC")) {
            throw new IllegalStateException("ISO timestamp display still contains T/Z markers.");
        }
        if (!UtcTimestampFormatter.formatOrOriginal("permanent").equals("permanent")) {
            throw new IllegalStateException("Non-timestamp labels must remain unchanged.");
        }
        System.out.println("UTC timestamp format check passed (date and current clock time explicitly UTC).");
    }
}

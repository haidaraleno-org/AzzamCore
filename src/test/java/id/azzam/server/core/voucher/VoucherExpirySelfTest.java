package id.azzam.server.core.voucher;

import java.time.Instant;

/** Dependency-free checks for flexible voucher expiry parsing. */
public final class VoucherExpirySelfTest {
    private VoucherExpirySelfTest() {}

    public static void main(String[] args) {
        Instant start = Instant.parse("2026-01-31T12:00:00Z");
        check("30s", start, "2026-01-31T12:00:30Z");
        check("15min", start, "2026-01-31T12:15:00Z");
        check("1h", start, "2026-01-31T13:00:00Z");
        check("1d", start, "2026-02-01T12:00:00Z");
        check("1w", start, "2026-02-07T12:00:00Z");
        // Changed: month durations are calendar months and correctly clamp January 31 to February 28.
        check("1m", start, "2026-02-28T12:00:00Z");
        check("1y", start, "2027-01-31T12:00:00Z");
        VoucherExpiry.Parsed permanent = VoucherExpiry.parse("perm", start);
        if (!permanent.permanent() || permanent.expiresAt() != null || !permanent.normalized().equals("perm")) {
            throw new IllegalStateException("Permanent voucher expiry was not represented correctly.");
        }
        for (String invalid : new String[] {"0d", "-1d", "0min", "1mo", "30", "", "forever"}) {
            boolean rejected = false;
            try { VoucherExpiry.parse(invalid, start); }
            catch (IllegalArgumentException expected) { rejected = true; }
            if (!rejected) throw new IllegalStateException("Invalid expiry token was accepted: " + invalid);
        }
        // Changed: assert newly generated voucher codes contain random code characters only, with no branded prefix.
        String generated = VoucherCodeGenerator.generate(new java.security.SecureRandom(), 4, 4);
        if (!generated.matches("[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{4}(-[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{4}){3}")
               ) {
            throw new IllegalStateException("Voucher code generator did not produce a pure random code: " + generated);
        }
        System.out.println("Voucher utility self-test passed (s/min/h/d/w/calendar m/y/perm/random code/invalid tokens).");
    }

    private static void check(String token, Instant start, String expected) {
        Instant actual = VoucherExpiry.parse(token, start).expiresAt();
        if (!Instant.parse(expected).equals(actual)) {
            throw new IllegalStateException(token + " expected " + expected + " but got " + actual);
        }
    }
}

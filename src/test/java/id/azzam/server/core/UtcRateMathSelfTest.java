package id.azzam.server.core;

import id.azzam.server.core.util.UtcRateMath;

import java.time.Instant;
import java.time.LocalDate;

/** Dependency-free smoke tests for the UTC-only date boundary and integer pricing rules. */
public final class UtcRateMathSelfTest {
    public static void main(String[] args) {
        // Changed: verify that the exchange-day boundary is midnight UTC, not midnight in WIB.
        Instant beforeUtcMidnight = Instant.parse("2026-12-24T23:59:59Z");
        Instant atUtcMidnight = Instant.parse("2026-12-25T00:00:00Z");
        require(UtcRateMath.utcDate(beforeUtcMidnight).equals(LocalDate.parse("2026-12-24")), "previous UTC date");
        require(UtcRateMath.utcDate(atUtcMidnight).equals(LocalDate.parse("2026-12-25")), "new UTC date");
        require(UtcRateMath.nextUtcMidnight(beforeUtcMidnight).equals(atUtcMidnight), "next UTC boundary");
        require(UtcRateMath.cost(500_000L, 3L) == 1_500_000L, "exact Rupiah multiplication");
        expectOverflow(() -> UtcRateMath.cost(Long.MAX_VALUE, 2L));
        System.out.println("AzzamCore UTC/rate smoke tests passed.");
    }

    private static void require(boolean condition, String label) {
        if (!condition) throw new AssertionError("Failed: " + label);
    }

    private static void expectOverflow(Runnable operation) {
        try {
            operation.run();
            throw new AssertionError("Expected arithmetic overflow.");
        } catch (ArithmeticException expected) {
            // Expected overflow proves amounts cannot silently wrap into a cheaper transaction.
        }
    }
}

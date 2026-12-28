package id.azzam.server.core;

import id.azzam.server.core.util.RupiahFormatter;

/** Dependency-free check for Indonesian Rupiah presentation. */
public final class RupiahFormatterSelfTest {
    private RupiahFormatterSelfTest() {}

    public static void main(String[] args) {
        // Changed: guard the requested punctuation, grouping, prefix spacing, and mandatory decimal digits.
        if (!RupiahFormatter.format(123456L).equals("Rp 123.456,00")) {
            throw new IllegalStateException("Rupiah format must be Rp 123.456,00; got " + RupiahFormatter.format(123456L));
        }
        if (!RupiahFormatter.format(1000000L).equals("Rp 1.000.000,00")) {
            throw new IllegalStateException("Large Rupiah amounts must use dot grouping and comma decimals.");
        }
        if (!RupiahFormatter.format(0L).equals("Rp 0,00")) {
            throw new IllegalStateException("Zero Rupiah must retain two decimal places.");
        }
    }
}

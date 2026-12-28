package id.azzam.server.core.util;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** Formats Rupiah using Indonesian grouping and decimal separators. */
public final class RupiahFormatter {
    private RupiahFormatter() {}

    public static String format(long amount) {
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.forLanguageTag("id-ID"));
        symbols.setGroupingSeparator('.');
        symbols.setDecimalSeparator(',');
        // Changed: always show Indonesian thousands separators and exactly two decimal places.
        DecimalFormat formatter = new DecimalFormat("#,##0.00", symbols);
        formatter.setMinimumFractionDigits(2);
        formatter.setMaximumFractionDigits(2);
        return "Rp " + formatter.format(amount);
    }
}

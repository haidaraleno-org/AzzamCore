package azzam.core.tax;


import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.Locale;

/** Pure percentage-based tax calculations shared by shop purchases and Vault income. */
public final class TaxMath {
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal ZERO = new BigDecimal("0.00");

    /** Describes the original amount, calculated tax and resulting amount. */
    public record Breakdown(BigDecimal baseAmount, BigDecimal taxAmount, BigDecimal finalAmount) {}

    // keep gross income, server-income reduction, withholding, and net payout as separate values. Hiding a deduction would be arithmetic bullshit; the receipt must show where every rupiah went.
    public record IncomeBreakdown(BigDecimal grossAmount, BigDecimal adjustedAmount,
                                  BigDecimal serverAdjustmentAmount, BigDecimal taxAmount, BigDecimal netAmount) {}

    private TaxMath() {}

    /** Adds a configurable consumption-tax surcharge without changing the original base amount. */
    public static Breakdown addSurcharge(BigDecimal baseAmount, BigDecimal ratePercent) {
        BigDecimal base = normalize(baseAmount);
        BigDecimal tax = percentageOf(base, ratePercent);
        return new Breakdown(base, tax, normalize(base.add(tax)));
    }

    /** Withholds a configurable fixed percentage from an income amount. */
    public static Breakdown withhold(BigDecimal baseAmount, BigDecimal ratePercent) {
        BigDecimal base = normalize(baseAmount);
        BigDecimal tax = percentageOf(base, ratePercent);
        return new Breakdown(base, tax, normalize(base.subtract(tax).max(BigDecimal.ZERO)));
    }

    // apply the pre-existing server-income multiplier first, then the configured fixed income-tax percentage. the global reduction happens once; withholding applies to its result, never to an already-adjusted value again.
    public static IncomeBreakdown applyIncomeRules(BigDecimal grossAmount, BigDecimal serverMultiplier,
                                                    boolean withholdingEnabled, BigDecimal taxRatePercent) {
        if (grossAmount == null || grossAmount.signum() < 0) {
            throw new IllegalArgumentException("Gross income must be present and non-negative.");
        }
        BigDecimal gross = normalize(grossAmount);
        if (serverMultiplier == null || serverMultiplier.signum() < 0
                || serverMultiplier.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("Server income multiplier must be between 0 and 1.");
        }
        // multiply the original precision before rounding, matching the existing CashBankMath payout behavior.
        BigDecimal adjusted = normalize(grossAmount.multiply(serverMultiplier));
        BigDecimal serverAdjustment = normalize(gross.subtract(adjusted).max(BigDecimal.ZERO));
        BigDecimal taxRate = withholdingEnabled ? taxRatePercent : BigDecimal.ZERO;
        Breakdown withholding = withhold(adjusted, taxRate);
        return new IncomeBreakdown(gross, adjusted, serverAdjustment, withholding.taxAmount(), withholding.finalAmount());
    }

    /**
     * converts an owner-configured number to a safe percentage; non-finite YAML values fall back to the documented default.
     */
    public static double clampConfiguredPercent(double configuredPercent, double fallbackPercent) {
        if (!Double.isFinite(fallbackPercent) || fallbackPercent < 0.0 || fallbackPercent > 100.0) {
            throw new IllegalArgumentException("Fallback tax rate must be between 0% and 100%.");
        }
        if (!Double.isFinite(configuredPercent)) return fallbackPercent;
        return Math.max(0.0, Math.min(100.0, configuredPercent));
    }

    /** Calculates a two-decimal tax amount and rejects invalid rates instead of silently accepting them. */
    public static BigDecimal percentageOf(BigDecimal baseAmount, BigDecimal ratePercent) {
        BigDecimal base = normalize(baseAmount);
        if (ratePercent == null || ratePercent.signum() < 0 || ratePercent.compareTo(HUNDRED) > 0) {
            throw new IllegalArgumentException("Tax rate must be between 0% and 100%.");
        }
        return normalize(base.multiply(ratePercent).divide(HUNDRED, 8, RoundingMode.HALF_UP));
    }

    /** Rounds currency to Vault's two-decimal precision. */
    public static BigDecimal normalize(BigDecimal amount) {
        if (amount == null || amount.signum() < 0) {
            throw new IllegalArgumentException("Tax amounts must be present and non-negative.");
        }
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    /** Formats Rupiah with Indonesian grouping so the base is readable before its tax line. */
    public static String formatRupiah(BigDecimal amount) {
        NumberFormat format = NumberFormat.getNumberInstance(Locale.forLanguageTag("id-ID"));
        format.setGroupingUsed(true);
        format.setMinimumFractionDigits(0);
        format.setMaximumFractionDigits(2);
        return "Rp" + format.format(normalize(amount));
    }

    /** Formats a validated percentage without unnecessary trailing zeroes. */
    public static String formatPercent(BigDecimal percent) {
        if (percent == null || percent.signum() < 0 || percent.compareTo(HUNDRED) > 0) {
            throw new IllegalArgumentException("Tax rate must be between 0% and 100%.");
        }
        return percent.stripTrailingZeros().toPlainString();
    }
}

package azzam.core.shop;


import java.math.BigDecimal;
import java.math.RoundingMode;

/** Pure percentage arithmetic shared by EconomyShopGUI integration and its self-test. */
public final class BuyPriceRateMath {
    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

    private BuyPriceRateMath() {}

    // centralize all EconomyShopGUI purchase variants so BUY_SCREEN, stack buys, quick buys, and shopstands are covered.
    public static boolean isBuyTransactionType(String transactionType) {
        return transactionType != null && transactionType.toUpperCase(java.util.Locale.ROOT).contains("BUY");
    }

    public static BigDecimal totalPrice(BigDecimal basePrice, BigDecimal valueInPercent) {
        if (basePrice == null || valueInPercent == null || basePrice.signum() < 0
                || valueInPercent.signum() < 0) {
            throw new IllegalArgumentException("Base price and rate must be non-negative.");
        }
        // calculate every shop quote from the original base amount, never yesterday's transformed value. I am not compounding the rate until cobblestone needs a mortgage.
        return basePrice.multiply(valueInPercent).divide(ONE_HUNDRED, 2, RoundingMode.HALF_UP);
    }

    // console overrides accept finite non-negative percentages; player-set values still use configured bounds. authority comes from the command sender, not a string that says 'console'.
    public static BigDecimal parseNonNegativePercent(String input) {
        final BigDecimal value;
        try {
            if (input == null || input.length() > 64) throw new NumberFormatException("percentage too long");
            value = new BigDecimal(input.trim()).stripTrailingZeros();
        } catch (RuntimeException error) {
            throw new IllegalArgumentException("Enter a valid non-negative percentage.");
        }
        double asDouble = value.doubleValue();
        if (value.signum() < 0 || !Double.isFinite(asDouble) || asDouble < 0) {
            throw new IllegalArgumentException("Percentage must be non-negative and representable by the shop API.");
        }
        return value;
    }

    public static BigDecimal validatePercent(String input, BigDecimal minimum, BigDecimal maximum) {
        final BigDecimal value;
        try {
            value = new BigDecimal(input.trim()).stripTrailingZeros();
        } catch (RuntimeException error) {
            throw new IllegalArgumentException("Enter a valid percentage, such as 100 or 99.5.");
        }
        if (value.scale() > 2 || value.compareTo(minimum) < 0 || value.compareTo(maximum) > 0) {
            throw new IllegalArgumentException("Percentage must be between " + minimum.toPlainString()
                    + "% and " + maximum.toPlainString() + "% with at most two decimal places.");
        }
        return value;
    }
}

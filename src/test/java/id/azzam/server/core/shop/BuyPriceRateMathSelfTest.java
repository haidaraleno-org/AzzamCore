package id.azzam.server.core.shop;

import java.math.BigDecimal;

/** Build 11 checks the default percentage, manual validation, and original-price formula without Paper dependencies. */
public final class BuyPriceRateMathSelfTest {
    private BuyPriceRateMathSelfTest() {}

    public static void main(String[] args) {
        // Changed: 100% must preserve the original configured amount without material price movement.
        check("100.00", "100", "100.00");
        check("1234.50", "100", "1234.50");
        check("1234.50", "99.5", "1228.33");
        check("1234.50", "100.5", "1240.67");
        check("100", "110", "110.00");
        BigDecimal validated = BuyPriceRateMath.validatePercent("99.75", new BigDecimal("80"), new BigDecimal("110"));
        if (validated.compareTo(new BigDecimal("99.75")) != 0) throw new IllegalStateException("Manual percentage validation changed its value.");
        expectInvalid("79.99");
        expectInvalid("110.01");
        expectInvalid("100.001");
        expectInvalid("not-a-number");
        for (String buyType : java.util.List.of("BUY_SCREEN", "BUY_STACKS_SCREEN", "QUICK_BUY", "SHOPSTAND_BUY_SCREEN")) {
            if (!BuyPriceRateMath.isBuyTransactionType(buyType)) throw new IllegalStateException("Buy transaction type is not rate-adjusted: " + buyType);
        }
        for (String sellType : java.util.List.of("SELL_SCREEN", "SELL_ALL_SCREEN", "QUICK_SELL", "SHOPSTAND_SELL_SCREEN")) {
            if (BuyPriceRateMath.isBuyTransactionType(sellType)) throw new IllegalStateException("Sell transaction type must not be adjusted: " + sellType);
        }
        if (BuyPriceRateMath.parseNonNegativePercent("0.0001").compareTo(new BigDecimal("0.0001")) != 0
                || BuyPriceRateMath.parseNonNegativePercent("1000000").compareTo(new BigDecimal("1000000")) != 0) {
            throw new IllegalStateException("Console positive-unbounded percentage parsing changed.");
        }
        if (BuyPriceRateMath.parseNonNegativePercent("0").signum() != 0
                || BuyPriceRateMath.totalPrice(new BigDecimal("100"), BigDecimal.ZERO).compareTo(BigDecimal.ZERO.setScale(2)) != 0) {
            throw new IllegalStateException("Console 0% rate must be accepted as the free-price lower bound.");
        }
        expectUnboundedInvalid("-1"); expectUnboundedInvalid("Infinity");
        System.out.println("AzzamCore buy-price rate self-test passed (base × percent ÷ 100; bounded player values; unbounded non-negative console values).");
    }

    private static void check(String base, String percent, String expected) {
        BigDecimal actual = BuyPriceRateMath.totalPrice(new BigDecimal(base), new BigDecimal(percent));
        if (actual.compareTo(new BigDecimal(expected)) != 0) {
            throw new IllegalStateException(base + " at " + percent + "% expected " + expected + " but got " + actual);
        }
    }

    private static void expectUnboundedInvalid(String input) {
        try { BuyPriceRateMath.parseNonNegativePercent(input); }
        catch (IllegalArgumentException expected) { return; }
        throw new IllegalStateException("Invalid unbounded percentage was accepted: " + input);
    }

    private static void expectInvalid(String input) {
        try { BuyPriceRateMath.validatePercent(input, new BigDecimal("80"), new BigDecimal("110")); }
        catch (IllegalArgumentException expected) { return; }
        throw new IllegalStateException("Invalid percentage was accepted: " + input);
    }
}

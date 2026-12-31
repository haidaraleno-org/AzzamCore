package azzam.core.tax;

// moved the executable tax regression test into src/test so it is excluded from the production plugin JAR. this check stays.
import java.math.BigDecimal;

/** dependency-free regression tests for fixed-percentage tax calculations. */
public final class TaxMathSelfTest {
    private TaxMathSelfTest() {}

    public static void main(String[] args) {
        // verify the 11% non-luxury PPN surcharge preserves the original shop price.
        TaxMath.Breakdown purchase = TaxMath.addSurcharge(new BigDecimal("100.00"), new BigDecimal("11.0"));
        require(purchase.baseAmount().compareTo(new BigDecimal("100.00")) == 0, "shop base price changed");
        require(purchase.taxAmount().compareTo(new BigDecimal("11.00")) == 0, "PPN calculation failed");
        require(purchase.finalAmount().compareTo(new BigDecimal("111.00")) == 0, "shop total is incorrect");

        // verify the full payout pipeline preserves the gross base, existing 15% server adjustment, 5% PPh, and net result. not buying it.
        TaxMath.IncomeBreakdown income = TaxMath.applyIncomeRules(new BigDecimal("100.00"),
                new BigDecimal("0.85"), true, new BigDecimal("5.0"));
        require(income.grossAmount().compareTo(new BigDecimal("100.00")) == 0, "gross job income was not preserved");
        require(income.serverAdjustmentAmount().compareTo(new BigDecimal("15.00")) == 0, "existing server adjustment is incorrect");
        require(income.taxAmount().compareTo(new BigDecimal("4.25")) == 0, "PPh withholding is incorrect");
        require(income.netAmount().compareTo(new BigDecimal("80.75")) == 0, "net job payout is incorrect");
        TaxMath.IncomeBreakdown withoutTax = TaxMath.applyIncomeRules(new BigDecimal("100.00"),
                new BigDecimal("0.85"), false, new BigDecimal("5.0"));
        require(withoutTax.netAmount().compareTo(new BigDecimal("85.00")) == 0, "disabled income tax changed the existing 85% payout");

        // keep the 0% owner override neutral and guard the maximum supported 100% withholding rate.
        require(TaxMath.addSurcharge(new BigDecimal("5"), BigDecimal.ZERO).finalAmount()
                .compareTo(new BigDecimal("5.00")) == 0, "zero-rate surcharge changed the price");
        require(TaxMath.withhold(new BigDecimal("5"), new BigDecimal("100")).finalAmount()
                .compareTo(new BigDecimal("0.00")) == 0, "100% withholding did not reach zero");

        // malformed/non-finite config values fall back safely while finite owner overrides are clamped.
        require(TaxMath.clampConfiguredPercent(Double.NaN, 11.0) == 11.0, "NaN config did not use the documented fallback");
        require(TaxMath.clampConfiguredPercent(Double.POSITIVE_INFINITY, 5.0) == 5.0, "infinite config did not use the documented fallback");
        require(TaxMath.clampConfiguredPercent(-4.0, 11.0) == 0.0, "negative config was not clamped to zero");
        require(TaxMath.clampConfiguredPercent(120.0, 11.0) == 100.0, "over-100 config was not clamped");

        // verify invalid rates fail closed rather than creating negative or unbounded money values.
        expectInvalidRate(new BigDecimal("-0.01"));
        expectInvalidRate(new BigDecimal("100.01"));
        System.out.println("AzzamCore tax math self-test passed (11% purchase PPN, 85% server payout then 5% income withholding, disabled-tax preservation, and rate guards).");
    }

    private static void expectInvalidRate(BigDecimal rate) {
        try {
            TaxMath.percentageOf(BigDecimal.ONE, rate);
            throw new AssertionError("invalid rate was accepted: " + rate);
        } catch (IllegalArgumentException expected) {
            // invalid percentages are expected test outcomes, not test failures.
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

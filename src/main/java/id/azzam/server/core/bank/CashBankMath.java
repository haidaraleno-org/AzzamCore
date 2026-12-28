package id.azzam.server.core.bank;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Pure cash-cap calculations shared by the Vault router and its regression tests. */
public final class CashBankMath {
    public record Split(double cash, double bank) {}
    private CashBankMath() {}

    /** Splits a positive server deposit: fill spendable cash up to the cap, then route the remainder to bank. */
    public static Split split(double currentCash, double deposit, double cashCap) {
        if (!Double.isFinite(currentCash) || !Double.isFinite(deposit) || !Double.isFinite(cashCap)
                || currentCash < 0 || deposit < 0 || cashCap < 0) {
            throw new IllegalArgumentException("Cash split values must be finite and non-negative.");
        }
        double cashRoom = Math.max(0.0, cashCap - currentCash);
        double cashPart = Math.min(deposit, cashRoom);
        return new Split(cashPart, Math.max(0.0, deposit - cashPart));
    }

    /** Applies the server-income nerf once, rounding to the two-decimal Vault currency precision. */
    public static double applyIncomeMultiplier(double amount, double multiplier) {
        if (!Double.isFinite(amount) || !Double.isFinite(multiplier) || amount < 0 || multiplier < 0) {
            throw new IllegalArgumentException("Income and multiplier must be finite and non-negative.");
        }
        return BigDecimal.valueOf(amount).multiply(BigDecimal.valueOf(multiplier))
                .setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    /** Player-originated transfers are strict: a recipient may never overflow into bank. */
    public static boolean playerTransferFits(double currentCash, double amount, double cashCap) {
        if (!Double.isFinite(currentCash) || !Double.isFinite(amount) || !Double.isFinite(cashCap)
                || currentCash < 0 || amount <= 0 || cashCap < 0) return false;
        return amount <= Math.max(0.0, cashCap - currentCash) + 0.000001;
    }
}

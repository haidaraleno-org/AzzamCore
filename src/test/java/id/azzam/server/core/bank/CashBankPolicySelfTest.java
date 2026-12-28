package id.azzam.server.core.bank;

import id.azzam.server.core.economy.MoneyLimits;

/** Dependency-free contract test for capped cash, bank overflow and strict player-to-player payments. */
public final class CashBankPolicySelfTest {
    private CashBankPolicySelfTest() {}
    public static void main(String[] args) {
        CashBankMath.Split under = CashBankMath.split(100_000, 50_000, 1_000_000);
        require(under.cash() == 50_000 && under.bank() == 0, "under-cap server deposit stays in cash");
        CashBankMath.Split overflow = CashBankMath.split(990_000, 50_000, 1_000_000);
        require(overflow.cash() == 10_000 && overflow.bank() == 40_000, "server overflow moves to bank");
        CashBankMath.Split full = CashBankMath.split(1_000_000, 20_000, 1_000_000);
        require(full.cash() == 0 && full.bank() == 20_000, "full cash balance routes full reward to bank");
        require(CashBankMath.playerTransferFits(900_000, 100_000, 1_000_000), "player transfer fits at cap");
        require(!CashBankMath.playerTransferFits(900_001, 100_000, 1_000_000), "player transfer cannot overflow into bank");
        require(!CashBankMath.playerTransferFits(1_000_000, 1, 1_000_000), "full recipient rejects player payment");
        require(!CashBankMath.playerTransferFits(0, Double.NaN, 1_000_000), "non-finite transfer rejected");
        // Changed: every ordinary server income route is credited at 85%, while transfers and bank movement bypass this math.
        require(CashBankMath.applyIncomeMultiplier(1_000, 0.85) == 850.0, "global income is reduced by 15 percent");
        require(CashBankMath.applyIncomeMultiplier(1_200, 0.85) == 1_020.0, "premium kit net cash remains at least Rp1,000");
        require(CashBankMath.applyIncomeMultiplier(0, 0.85) == 0.0, "zero income stays zero");
        // Changed: keep BankService and VaultBridge on one exact-integer limit without a direct class dependency.
        require(MoneyLimits.MAX_EXACT_INTEGER_AMOUNT == 9_007_199_254_740_991L, "shared Vault-safe amount ceiling");
        boolean invalidMultiplierRejected = false;
        try { CashBankMath.applyIncomeMultiplier(1_000, Double.NaN); }
        catch (IllegalArgumentException expected) { invalidMultiplierRejected = true; }
        require(invalidMultiplierRejected, "non-finite income multiplier rejected");
        System.out.println("AzzamCore cash/bank policy self-test passed (cash cap, server overflow and strict player transfers).");
    }
    private static void require(boolean condition, String label) { if (!condition) throw new IllegalStateException("Cash/bank policy failed: " + label); }
}

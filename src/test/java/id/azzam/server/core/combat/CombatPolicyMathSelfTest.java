package id.azzam.server.core.combat;

/** Regression tests for combat logout cooldowns, death cash notes, and square Danger Zones. */
public final class CombatPolicyMathSelfTest {
    private CombatPolicyMathSelfTest() {}

    public static void main(String[] args) {
        if (CombatPolicyMath.addCumulativeCooldown(1_000, 0, 300_000) != 301_000)
            throw new IllegalStateException("A new logout penalty must start at now plus five minutes.");
        if (CombatPolicyMath.addCumulativeCooldown(1_000, 900_000, 300_000) != 1_200_000)
            throw new IllegalStateException("A second logout penalty must append to the existing cooldown.");
        if (CombatPolicyMath.addCumulativeCooldown(1_000, Long.MAX_VALUE - 10, 300_000) != Long.MAX_VALUE)
            throw new IllegalStateException("Cooldown accumulation must saturate safely instead of overflowing.");
        // Changed: passive cooldown starts at the natural expiry timestamp, not when the player next toggles or rejoins.
        if (CombatPolicyMath.cooldownAfterPassiveExpiry(20_000, 10_000, 0, 3_600_000) != 3_610_000
                || CombatPolicyMath.cooldownAfterPassiveExpiry(9_000, 10_000, 0, 3_600_000) != 0
                || CombatPolicyMath.cooldownAfterPassiveExpiry(20_000, 10_000, 5_000_000, 3_600_000) != 5_000_000) {
            throw new IllegalStateException("Natural passive expiry must start cooldown at expiry without shortening a longer existing cooldown.");
        }
        if (CombatPolicyMath.clampDeathCashDrop(200, 500, 450) != 200
                || CombatPolicyMath.clampDeathCashDrop(10_000, 500, 900) != 500
                || CombatPolicyMath.clampDeathCashDrop(0, 500, 500) != 0
                || CombatPolicyMath.clampDeathCashDrop(-5, 500, 500) != 0)
            throw new IllegalStateException("PvP death cash notes must be capped by current cash and configured maximum.");
        // Changed: wallets above Rp 5.000 scale the maximum death note to 10% of spendable cash, while lower wallets keep Rp 500.
        if (CombatPolicyMath.deathCashDropCeiling(5_000, 500, 5_000, 10.0) != 500
                || CombatPolicyMath.deathCashDropCeiling(10_000, 500, 5_000, 10.0) != 1_000
                || CombatPolicyMath.deathCashDropCeiling(100_000, 500, 5_000, 10.0) != 10_000
                || CombatPolicyMath.deathCashDropCeiling(2_000, 500, 5_000, 10.0) != 500) {
            throw new IllegalStateException("Death cash drops must scale above Rp 5.000 and retain the fixed cap below it.");
        }
        if (!CombatPolicyMath.insideSquare(32, -32, 0, 0, 32)
                || CombatPolicyMath.insideSquare(32.01, 0, 0, 0, 32)
                || CombatPolicyMath.insideSquare(0, 0, 100, 100, -1))
            throw new IllegalStateException("Danger Zone must use a bounded square with an inclusive edge.");
        System.out.println("Combat policy maths self-test passed (cumulative cooldown, cash-note caps, square Danger Zone bounds).");
    }
}

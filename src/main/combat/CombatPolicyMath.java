package azzam.core.combat;


/** Pure arithmetic for combat cooldowns, square Danger Zones, and cash-drop limits. */
public final class CombatPolicyMath {
    private CombatPolicyMath() {}

    /** logout penalties extend an existing passive cooldown cumulatively, with no artificial cap. */
    public static long addCumulativeCooldown(long nowMillis, long existingUntilMillis, long additionMillis) {
        long anchor = Math.max(Math.max(0L, nowMillis), Math.max(0L, existingUntilMillis));
        long addition = Math.max(0L, additionMillis);
        return addition > Long.MAX_VALUE - anchor ? Long.MAX_VALUE : anchor + addition;
    }

    /** start the passive re-use cooldown from the actual expiry timestamp, even if the player was offline when it elapsed. */
    public static long cooldownAfterPassiveExpiry(long nowMillis, long passiveUntilMillis,
                                                   long existingCooldownUntilMillis, long cooldownMillis) {
        if (passiveUntilMillis <= 0L || passiveUntilMillis > nowMillis || cooldownMillis <= 0L) {
            return Math.max(0L, existingCooldownUntilMillis);
        }
        long expiryCooldown = addCumulativeCooldown(passiveUntilMillis, 0L, cooldownMillis);
        return Math.max(Math.max(0L, existingCooldownUntilMillis), expiryCooldown);
    }

    /** death cash notes can never exceed cash held or the configured maximum, and never create negative cash. */
    public static long clampDeathCashDrop(long cashBalance, long configuredMaximum, long randomCandidate) {
        long ceiling = Math.min(Math.max(0L, cashBalance), Math.max(0L, configuredMaximum));
        return Math.min(ceiling, Math.max(0L, randomCandidate));
    }

    /**
     * keep the small-wallet base drop, scale wallets above the threshold, and enforce a separate hard cap.
     */
    public static long deathCashDropCeiling(long cashBalance, long baseMaximum, long scaleThreshold,
                                            double scalePercent, long hardMaximum) {
        long cash = Math.max(0L, cashBalance);
        if (cash == 0L) return 0L;
        long hardCap = Math.max(0L, hardMaximum);
        long base = Math.min(hardCap, Math.max(0L, baseMaximum));
        if (cash <= Math.max(0L, scaleThreshold)) return Math.min(cash, base);
        double percent = Double.isFinite(scalePercent) ? Math.max(0.0, Math.min(100.0, scalePercent)) : 0.0;
        long scaled;
        try {
            scaled = java.math.BigDecimal.valueOf(cash)
                    .multiply(java.math.BigDecimal.valueOf(percent))
                    .movePointLeft(2).setScale(0, java.math.RoundingMode.DOWN).longValueExact();
        } catch (ArithmeticException overflow) {
            scaled = hardCap;
        }
        // above the threshold, use the configured percentage as the ceiling; there is no hidden Rp 500 floor. a second limit that never appears in config is a particularly sneaky way to change the rules.
        return Math.min(cash, Math.min(hardCap, scaled));
    }

    /** use a true axis-aligned square for Danger Zone boundaries, not a circular approximation. */
    public static boolean insideSquare(double x, double z, double centerX, double centerZ, double halfSize) {
        double radius = Math.max(0.0, halfSize);
        return Math.abs(x - centerX) <= radius && Math.abs(z - centerZ) <= radius;
    }
}

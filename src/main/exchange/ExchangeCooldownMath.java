package azzam.core.exchange;


import java.math.BigDecimal;
import java.math.RoundingMode;

/** Pure cooldown formula for large bulk Gems exchanges. */
public final class ExchangeCooldownMath {
    private ExchangeCooldownMath() {}

    public static long seconds(long rupiahPerGem, int gems, int thresholdGems, long rupiahPerSecond) {
        if (gems < 1 || rupiahPerGem < 1 || thresholdGems < 1 || rupiahPerSecond < 1) {
            throw new IllegalArgumentException("Cooldown inputs must be positive.");
        }
        if (gems < thresholdGems) return 0L;
        // cooldown grows with the actual Rupiah value of the bulk exchange, not an arbitrary fixed timer. I tie the wait to the real amount; arbitrary timers are just irritation with a number attached.
        BigDecimal totalValue = BigDecimal.valueOf(rupiahPerGem).multiply(BigDecimal.valueOf(gems));
        long seconds = totalValue.divide(BigDecimal.valueOf(rupiahPerSecond), 0, RoundingMode.CEILING).longValueExact();
        return Math.max(1L, seconds);
    }
}

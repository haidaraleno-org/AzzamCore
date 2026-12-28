package id.azzam.server.core.exchange;

/** Dependency-free Build 11 tests for bulk exchange cooldown thresholds and value scaling. */
public final class ExchangeCooldownMathSelfTest {
    private ExchangeCooldownMathSelfTest() {}
    public static void main(String[] args) {
        if (ExchangeCooldownMath.seconds(1_000_000L, 999, 1_000, 10_000_000_000L) != 0L) throw new IllegalStateException("Below-threshold exchange must have no cooldown.");
        if (ExchangeCooldownMath.seconds(1_000_000L, 1_000, 1_000, 10_000_000_000L) != 1L) throw new IllegalStateException("Threshold exchange must receive the minimum one-second cooldown.");
        if (ExchangeCooldownMath.seconds(1_000_000L, 1_000_000, 1_000, 10_000_000_000L) != 100L) throw new IllegalStateException("Cooldown must scale with total Rupiah value.");
        if (ExchangeCooldownMath.seconds(1_500_000L, 1_000_000, 1_000, 10_000_000_000L) != 150L) throw new IllegalStateException("Cooldown must use the rate actually charged.");
        System.out.println("AzzamCore bulk-exchange cooldown self-test passed (below-1k bypass; proportional 1k..1m cooldown). ");
    }
}

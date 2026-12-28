package id.azzam.server.core.economy;

/** Dependency-free regression checks for the Build 11 explicit Gems quantity controls. */
public final class GemsQuantitySelfTest {
    private GemsQuantitySelfTest() {}

    public static void main(String[] args) {
        // Changed: confirm the eight GUI buttons apply exact one-, four-, sixteen-, and sixty-four-Gem changes.
        int current = 100;
        for (int delta : new int[]{-1, 1, -4, 4, -16, 16, -64, 64}) {
            int actual = GemsQuantity.adjust(current, delta, 1_000_000);
            if (actual != current + delta) throw new IllegalStateException("Incorrect exact Gems quantity delta: " + delta);
        }
        // Changed: protect the one-Gem lower bound and one-million transaction cap without integer overflow.
        if (GemsQuantity.adjust(1, -64, 1_000_000) != 1
                || GemsQuantity.adjust(999_999, 64, 1_000_000) != 1_000_000
                || GemsQuantity.adjust(Integer.MAX_VALUE, 64, 1_000_000) != 1_000_000
                || GemsQuantity.adjust(1, 64, 0) != 1) {
            throw new IllegalStateException("Gems quantity selector is not safely clamped.");
        }
        System.out.println("Gems quantity self-test passed (explicit +/-1, +/-4, +/-16, +/-64 controls; 1..1,000,000 bounds).");
    }
}

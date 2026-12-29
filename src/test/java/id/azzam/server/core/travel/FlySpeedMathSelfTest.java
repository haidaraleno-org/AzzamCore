package id.azzam.server.core.travel;

/** Dependency-free regression tests for the MOD+-only 1-10 fly-speed scale. */
public final class FlySpeedMathSelfTest {
    private FlySpeedMathSelfTest() {}

    public static void main(String[] args) {
        // Changed: cover all supported levels and confirm level 1 maps to Minecraft's normal 0.1 fly speed.
        for (int level = FlySpeedMath.MIN_LEVEL; level <= FlySpeedMath.MAX_LEVEL; level++) {
            float actual = FlySpeedMath.toBukkitSpeed(level);
            if (Math.abs(actual - (level / 10.0f)) > 0.00001f
                    || FlySpeedMath.fromBukkitSpeed(actual) != level) {
                throw new IllegalStateException("Fly speed conversion failed at level " + level + ".");
            }
        }
        if (FlySpeedMath.parseLevel("reset") != FlySpeedMath.DEFAULT_LEVEL
                || FlySpeedMath.parseLevel("RESET") != FlySpeedMath.DEFAULT_LEVEL
                || FlySpeedMath.parseLevel("10") != 10) {
            throw new IllegalStateException("Fly speed reset or parsing failed.");
        }
        assertInvalid("0");
        assertInvalid("11");
        assertInvalid("1.5");
        assertInvalid("fast");
        if (FlySpeedMath.fromBukkitSpeed(Float.NaN) != FlySpeedMath.DEFAULT_LEVEL
                || FlySpeedMath.fromBukkitSpeed(2.0f) != FlySpeedMath.MAX_LEVEL
                || FlySpeedMath.fromBukkitSpeed(0.0f) != FlySpeedMath.MIN_LEVEL) {
            throw new IllegalStateException("Fly speed reporting did not safely clamp unexpected values.");
        }
        System.out.println("AzzamCore fly-speed self-test passed (1-10 scale; reset; Bukkit conversion; invalid-input guards).");
    }

    private static void assertInvalid(String input) {
        try {
            FlySpeedMath.parseLevel(input);
            throw new IllegalStateException("Invalid fly speed was accepted: " + input);
        } catch (IllegalArgumentException expected) {
            // Expected: unsupported speed values must be rejected rather than silently clamped.
        }
    }
}

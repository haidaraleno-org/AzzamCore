package azzam.core.travel;


/** Pure conversion and validation for AzzamCore's staff-only /fly speed scale. */
public final class FlySpeedMath {
    public static final int MIN_LEVEL = 1;
    public static final int MAX_LEVEL = 10;
    public static final int DEFAULT_LEVEL = 1;

    private FlySpeedMath() {}

    // expose an Essentials-like 1-10 scale while mapping it safely to Bukkit's 0.1-1.0 fly-speed range.
    public static float toBukkitSpeed(int level) {
        if (level < MIN_LEVEL || level > MAX_LEVEL) {
            throw new IllegalArgumentException("Fly speed must be between 1 and 10.");
        }
        return level / 10.0f;
    }

    // parse the explicit reset keyword as the normal Minecraft fly-speed default (1/10). resetting speed must not revoke flight another plugin granted; that would be a pretty gross side effect.
    public static int parseLevel(String input) {
        if (input == null) throw new IllegalArgumentException("Fly speed must be between 1 and 10, or 'reset'.");
        if (input.equalsIgnoreCase("reset")) return DEFAULT_LEVEL;
        final int level;
        try {
            level = Integer.parseInt(input);
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("Fly speed must be a whole number from 1 to 10, or 'reset'.", error);
        }
        if (level < MIN_LEVEL || level > MAX_LEVEL) {
            throw new IllegalArgumentException("Fly speed must be between 1 and 10.");
        }
        return level;
    }

    // report the nearest supported 1-10 level when reading an existing Bukkit fly-speed value. i am not stealing Creative mode just because a player crossed a region line.
    public static int fromBukkitSpeed(float speed) {
        if (!Float.isFinite(speed)) return DEFAULT_LEVEL;
        return Math.max(MIN_LEVEL, Math.min(MAX_LEVEL, Math.round(speed * 10.0f)));
    }
}

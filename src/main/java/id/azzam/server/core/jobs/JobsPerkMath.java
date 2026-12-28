package id.azzam.server.core.jobs;

/** Pure threshold policy for the optional Jobs Reborn perk bridge. */
public final class JobsPerkMath {
    private JobsPerkMath() {}

    // Changed: the four configured milestones map to intentionally small 1-4% utility perks.
    public static int tierFor(int level) {
        if (level >= 100) return 4;
        if (level >= 50) return 3;
        if (level >= 25) return 2;
        if (level >= 10) return 1;
        return 0;
    }

    // Changed: clamp external/config-derived perk tiers before using them as a percentage chance/bonus.
    public static int percentForTier(int tier) {
        return Math.max(0, Math.min(4, tier));
    }
}

package id.azzam.server.core.jobs;

/** Dependency-free regression checks for Jobs Reborn level perk thresholds. */
public final class JobsPerkMathSelfTest {
    private JobsPerkMathSelfTest() {}

    public static void main(String[] args) {
        // Changed: verify every boundary and the upper/lower clamp so a future perk cannot exceed 4%.
        int[] levels = {0, 9, 10, 24, 25, 49, 50, 99, 100, 150};
        int[] expected = {0, 0, 1, 1, 2, 2, 3, 3, 4, 4};
        for (int index = 0; index < levels.length; index++) {
            if (JobsPerkMath.tierFor(levels[index]) != expected[index]) {
                throw new IllegalStateException("Unexpected Jobs perk tier at level " + levels[index]);
            }
        }
        if (JobsPerkMath.percentForTier(-1) != 0 || JobsPerkMath.percentForTier(8) != 4) {
            throw new IllegalStateException("Jobs perk strength must remain clamped to 0-4%.");
        }
        System.out.println("Jobs perk math self-test passed (levels 10/25/50/100; maximum 4%).");
    }
}

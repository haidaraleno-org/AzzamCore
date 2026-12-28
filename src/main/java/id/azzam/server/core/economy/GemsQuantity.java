package id.azzam.server.core.economy;

/** Bounded quantity arithmetic for the dedicated Gems GUI +/- controls. */
public final class GemsQuantity {
    private GemsQuantity() {}

    public static int adjust(int current, int delta, int maximumGems) {
        // Changed: the GUI uses explicit +/-1, +/-4, +/-16, and +/-64 buttons, so each click applies its exact delta.
        int maximum = Math.max(1, maximumGems);
        long adjusted = (long) Math.max(1, current) + delta;
        return (int) Math.max(1L, Math.min((long) maximum, adjusted));
    }
}

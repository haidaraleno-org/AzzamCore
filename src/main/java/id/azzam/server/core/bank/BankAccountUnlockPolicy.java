package id.azzam.server.core.bank;

/** Pure eligibility policy for opening a bank account at the Banker NPC. */
public final class BankAccountUnlockPolicy {
    private static final double EPSILON = 0.000001;

    private BankAccountUnlockPolicy() {}

    /** Changed: keep the Rp 2,000 plus completed-quest gate testable and independent of Vault/Paper. */
    public static boolean canOpen(double cashBalance, int completedQuests, long openingFee, int requiredQuests) {
        if (!Double.isFinite(cashBalance) || cashBalance < 0.0) return false;
        return cashBalance + EPSILON >= Math.max(0L, openingFee)
                && completedQuests >= Math.max(0, requiredQuests);
    }
}

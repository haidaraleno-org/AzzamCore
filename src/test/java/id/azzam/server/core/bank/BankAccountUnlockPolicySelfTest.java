package id.azzam.server.core.bank;

/** Regression tests for the Banker NPC's cash and completed-quest unlock gate. */
public final class BankAccountUnlockPolicySelfTest {
    private BankAccountUnlockPolicySelfTest() {}

    public static void main(String[] args) {
        if (BankAccountUnlockPolicy.canOpen(2_000, 2, 2_000, 2) == false)
            throw new IllegalStateException("Exactly Rp 2,000 and two completed quests must unlock an account.");
        if (BankAccountUnlockPolicy.canOpen(1_999, 2, 2_000, 2))
            throw new IllegalStateException("A player below the opening fee must not open an account.");
        if (BankAccountUnlockPolicy.canOpen(2_000, 1, 2_000, 2))
            throw new IllegalStateException("A player with fewer than two completed quests must not open an account.");
        if (BankAccountUnlockPolicy.canOpen(Double.NaN, 99, 2_000, 2)
                || BankAccountUnlockPolicy.canOpen(Double.POSITIVE_INFINITY, 99, 2_000, 2))
            throw new IllegalStateException("Non-finite Vault balances must not pass the bank-opening gate.");
        if (!BankAccountUnlockPolicy.canOpen(0, 0, 0, 0))
            throw new IllegalStateException("Zero-value gates must remain configurable for test/staging environments.");
        System.out.println("Bank account unlock policy self-test passed (fee, quest count, non-finite balances, configurable thresholds).");
    }
}

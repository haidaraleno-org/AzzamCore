package id.azzam.server.core.economy;

/** Shared safe bounds for values passed through Vault's double-based economy API. */
public final class MoneyLimits {
    // Changed: keep the IEEE-754 exact-integer ceiling in a neutral utility so the bank ledger does not depend on VaultBridge.
    public static final long MAX_EXACT_INTEGER_AMOUNT = 9_007_199_254_740_991L;

    private MoneyLimits() {}
}

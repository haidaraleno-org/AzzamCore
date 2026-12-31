package azzam.core.economy;


/** Shared safe bounds for values passed through Vault's double-based economy API. */
public final class MoneyLimits {
    // keep the IEEE-754 exact-integer ceiling in a neutral utility so the bank ledger does not depend on VaultBridge. I keep the limit provider-neutral; changing the economy hook must not change what Java can represent exactly.
    public static final long MAX_EXACT_INTEGER_AMOUNT = 9_007_199_254_740_991L;

    private MoneyLimits() {}
}

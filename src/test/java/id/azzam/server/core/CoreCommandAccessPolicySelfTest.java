package id.azzam.server.core;

/** Regression test proving /azzamcore is private to console, operators, and DEV/ownership members inheriting DEV. */
public final class CoreCommandAccessPolicySelfTest {
    private CoreCommandAccessPolicySelfTest() {}

    public static void main(String[] args) {
        if (!CoreCommandAccessPolicy.canUse(true, false, false)) throw new IllegalStateException("Console must retain access.");
        if (!CoreCommandAccessPolicy.canUse(false, true, false)) throw new IllegalStateException("Operators must retain access.");
        if (!CoreCommandAccessPolicy.canUse(false, false, true)) throw new IllegalStateException("DEV members must retain access.");
        if (CoreCommandAccessPolicy.canUse(false, false, false)) throw new IllegalStateException("Ordinary non-OP/non-DEV players must be denied.");
        System.out.println("AzzamCore root-command access policy passed (console, OP, DEV and DEV-inheriting ownership).");
    }
}

package azzam.core;


/** Regression test proving the root remains private except for the single MOD+ Mischief Protocol subcommand. */
public final class CoreCommandAccessPolicySelfTest {
    private CoreCommandAccessPolicySelfTest() {}

    public static void main(String[] args) {
        if (!CoreCommandAccessPolicy.canUse(true, false, false)) throw new IllegalStateException("Console must retain access.");
        if (!CoreCommandAccessPolicy.canUse(false, true, false)) throw new IllegalStateException("Operators must retain access.");
        if (!CoreCommandAccessPolicy.canUse(false, false, true)) throw new IllegalStateException("DEV members must retain access.");
        if (CoreCommandAccessPolicy.canUse(false, false, false)) throw new IllegalStateException("Ordinary non-OP/non-DEV players must be denied.");
        // MOD+ can see and invoke only the Mischief Protocol subcommand, not help or admin routes. keep this boundary executable; a permission promise in a comment is decorative.
        if (!CoreCommandAccessPolicy.canSeeRoot(false, false, false, true)) throw new IllegalStateException("Mischief Protocol staff must see the root command token.");
        if (!CoreCommandAccessPolicy.canUseInvocation(false, false, false, true, "troll", "fakecrash", "Alice")) throw new IllegalStateException("MOD+ must access /azzamcore troll.");
        if (CoreCommandAccessPolicy.canUseInvocation(false, false, false, true, "help")) throw new IllegalStateException("MOD+ must not access administrative root help.");
        if (CoreCommandAccessPolicy.canUseInvocation(false, false, false, true, "rank", "list")) throw new IllegalStateException("MOD+ must not access rank administration.");
        if (CoreCommandAccessPolicy.canUseInvocation(false, false, false, false, "troll")) throw new IllegalStateException("Players without azzamcore.troll must be denied the prank subcommand.");
        System.out.println("AzzamCore root access passed: console/OP/DEV administration plus the MOD+ /azzamcore troll exception.");
    }
}

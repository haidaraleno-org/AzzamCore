package azzam.core;


/** Pure access policy for the private /azzamcore administration root and its one MOD+ exception. */
public final class CoreCommandAccessPolicy {
    private CoreCommandAccessPolicy() {}

    /** access is based on console, Bukkit operator status, or actual DEV membership including ownership groups inheriting DEV. */
    public static boolean canUse(boolean console, boolean operator, boolean devMember) {
        return console || operator || devMember;
    }

    // the MOD+ may access only the "troll" subcommand; help and every administrative area remain DEV/OP/console-only.
    public static boolean canUseInvocation(boolean console, boolean operator, boolean devMember,
                                           boolean mischiefPermission, String... args) {
        if (canUse(console, operator, devMember)) return true;
        return mischiefPermission && args.length > 0 && args[0].equalsIgnoreCase("troll");
    }

    // paper's argument-free canUse hook exposes the root label only to full admins or Mischief Protocol staff.
    public static boolean canSeeRoot(boolean console, boolean operator, boolean devMember, boolean mischiefPermission) {
        return canUse(console, operator, devMember) || mischiefPermission;
    }
}

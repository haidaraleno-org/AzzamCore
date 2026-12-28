package id.azzam.server.core;

/** Pure access policy for the sensitive /azzamcore command root. */
public final class CoreCommandAccessPolicy {
    private CoreCommandAccessPolicy() {}

    /** Changed: access is based on console, Bukkit operator status, or actual DEV membership including ownership groups inheriting DEV. */
    public static boolean canUse(boolean console, boolean operator, boolean devMember) {
        return console || operator || devMember;
    }
}

package azzam.core.rank;


import java.util.Locale;
import java.util.Set;
import java.util.List;
import java.util.Optional;
import java.util.Comparator;

/** Classifies only explicitly reviewed plugin maintenance permissions as DEV-only. */
public final class PluginPermissionAuditPolicy {
    // replace broad namespace/keyword heuristics with a reviewed allowlist of genuinely privileged operations.
    private static final Set<String> SENSITIVE_EXACT = Set.of(
            "azzamcore.rank.audit", "azzamcore.debug", "azzamcore.rate.manage",
            "azzamcore.shoprate.manage", "azzamcore.voucher.manage", "azzamcore.transaction.manage",
            "chunky.command.debug", "chunky.command.reload", "economyshopgui.eshop.import",
            "fawe.admin", "fawe.reload", "fawe.bypass", "fawe.bypass.regions",
            "grim.disabled", "grim.exempt", "grim.nomodifypacket", "grim.nosetback",
            "grim.verbose", "grim.verbose.enable-on-join",
            "libsdisguises.config", "libsdisguises.debug", "libsdisguises.reload",
            "lpc.reload", "luckperms.user.parent.addtemp", "luckperms.user.parent.remove",
            "nantibot.admin", "nlogin.admin",
            "placeholderapi.admin", "placeholderapi.reload", "placeholderapi.register", "placeholderapi.unregister",
            "tab.reload", "tbp.admin", "tbp.reload", "tbp.settings", "tbp.stop",
            "bukkit.command.stop", "minecraft.command.op", "supervanish.manage",
            "spark.profiler", "faststats.debug", "ncore.config", "lagfixer.reload",
            "commandwhitelist.admin"
    );
    // retired server-plugin permissions are omitted from the DEV-only classification.

    // sensitive plugin permission families are limited to known maintenance subtrees. the allowlist stays deliberately small; broad prefix matching would turn unrelated admin nodes into false alarms.
    private static final Set<String> SENSITIVE_PREFIXES = Set.of(
            "economyshopgui.eshop.editor", "economyshopgui.eshop.logs",
            "economyshopgui.eshop.shopstands", "tbp.admin", "luckperms.group.permission",
            "luckperms.group.parent", "luckperms.user.permission",
            "luckperms.user.parent", "pluginmanager.admin", "pluginmanager.command"
    );

    // represent stored permission grants in a dependency-free form so grant precedence can be regression-tested.
    public record GrantPattern(String permission, boolean value, int weight, String sourceGroup) {
        // keep the old three-argument constructor for existing policy tests while recording grant provenance in live audits.
        public GrantPattern(String permission, boolean value, int weight) {
            this(permission, value, weight, "");
        }
    }

    private PluginPermissionAuditPolicy() {}

    public static boolean isSensitive(String permission) {
        if (permission == null || permission.isBlank()) return false;
        String normalized = permission.toLowerCase(Locale.ROOT);

        // broad wildcards are evaluated against individual registered nodes, never classified as sensitive by themselves.
        if (normalized.equals("*") || normalized.endsWith(".*")) return false;
        // grim alert viewing is intentionally available to ADMIN and must never be labelled DEV-only.
        if (normalized.equals("grim.alerts") || normalized.startsWith("grim.alerts.")) return false;
        // worldEdit operations remain ADMIN-accessible; only the separate FAWE maintenance nodes above are restricted.
        if (normalized.equals("worldedit") || normalized.startsWith("worldedit.")) return false;
        if (SENSITIVE_EXACT.contains(normalized)) return true;
        for (String prefix : SENSITIVE_PREFIXES) {
            if (normalized.equals(prefix) || normalized.startsWith(prefix + ".")) return true;
        }
        return false;
    }

    /** Checks whether an exact or LuckPerms wildcard grant can match a registered permission. */
    public static boolean matchesPermissionPattern(String pattern, String permission) {
        if (pattern == null || permission == null) return false;
        String normalizedPattern = pattern.toLowerCase(Locale.ROOT);
        String normalizedPermission = permission.toLowerCase(Locale.ROOT);
        if (normalizedPattern.equals("*")) return true;
        if (normalizedPattern.equals(normalizedPermission)) return true;
        if (normalizedPattern.endsWith(".*")) {
            String prefix = normalizedPattern.substring(0, normalizedPattern.length() - 1);
            return normalizedPermission.startsWith(prefix);
        }
        return false;
    }

    // use one tested grant resolver for DEV coverage, ADMIN restrictions, and explicit DEV denials.
    public static Optional<GrantPattern> winningGrant(List<GrantPattern> grants, String permission) {
        return grants.stream()
                .filter(grant -> matchesPermissionPattern(grant.permission(), permission))
                .max(Comparator
                        .comparingInt((GrantPattern grant) -> permissionPatternSpecificity(grant.permission()))
                        .thenComparingInt(GrantPattern::weight)
                        .thenComparingInt(grant -> grant.value() ? 0 : 1));
    }

    /** Returns narrowly scoped LuckPerms fixes for positive grants that enable retired MEMBER FAWE nodes. */
    public static List<String> legacyDefaultFaweRemediationCommands(List<GrantPattern> directGrants) {
        Set<String> retiredNodes = Set.of("worldedit.replacenear", "fawe.worldguard", "fawe.worldguard.member");
        Set<String> commands = new java.util.TreeSet<>();
        // unset exact stale nodes, but override broad wildcards narrowly so unrelated default permissions survive.
        for (String retiredNode : retiredNodes) {
            Optional<GrantPattern> winning = winningGrant(directGrants, retiredNode);
            if (winning.isEmpty() || !winning.get().value()) continue;
            if (winning.get().permission().equals(retiredNode)) {
                commands.add("lp group default permission unset " + retiredNode);
            } else {
                commands.add("lp group default permission set " + retiredNode + " false");
            }
        }
        return List.copyOf(commands);
    }

    /** Exact nodes outrank namespace wildcards, which outrank the global wildcard. */
    public static int permissionPatternSpecificity(String pattern) {
        if (pattern == null || pattern.isBlank()) return -1;
        String normalized = pattern.toLowerCase(Locale.ROOT);
        if (normalized.equals("*")) return 0;
        if (normalized.endsWith(".*")) return normalized.length() - 1;
        return 10_000 + normalized.length();
    }

    public static boolean isExplicitlyDeniedForDev(String permission) {
        String normalized = permission == null ? "" : permission.toLowerCase(Locale.ROOT);
        return normalized.equals("lpc.muted") || normalized.equals("azzamcore.moderation.bypass");
    }
}

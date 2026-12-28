package id.azzam.server.core.rank;

import java.util.List;

/** Dependency-free regression tests for DEV-only permissions, ordinary ADMIN permissions and legacy default FAWE cleanup. */
public final class PluginPermissionAuditPolicySelfTest {
    private PluginPermissionAuditPolicySelfTest() {}

    public static void main(String[] args) {
        // Changed: only explicitly reviewed debugging/configuration/bypass permissions are DEV-only.
        List<String> sensitive = List.of(
                "luckperms.group.permission.set", "luckperms.user.parent.addtemp", "luckperms.user.parent.remove",
                "tab.reload", "placeholderapi.admin", "placeholderapi.reload", "lpc.reload",
                "grim.disabled", "grim.exempt", "grim.nomodifypacket", "grim.nosetback", "grim.verbose",
                "azzamcore.rank.audit", "azzamcore.debug", "chunky.command.debug", "chunky.command.reload",
                "fawe.admin", "fawe.reload", "fawe.bypass", "fawe.bypass.regions",
                "libsdisguises.config", "libsdisguises.debug", "libsdisguises.reload",
                "economyshopgui.eshop.editor.save", "economyshopgui.eshop.import", "economyshopgui.eshop.logs.export",
                "economyshopgui.eshop.shopstands.create", "tbp.admin.moderation", "nantibot.admin", "nlogin.admin",
                "tbp.admin", "tbp.reload", "tbp.settings", "tbp.stop"
        );
        for (String node : sensitive) {
            if (!PluginPermissionAuditPolicy.isSensitive(node)) {
                throw new IllegalStateException("Expected DEV-only permission was not classified as sensitive: " + node);
            }
        }

        // Changed: ADMIN's required Grim alerts, Chunky operations and complete WorldEdit namespace must remain ordinary.
        List<String> ordinary = List.of(
                "grim.alerts", "grim.alerts.enable-on-join", "grim.brand", "grim.performance", "grim.profile", "grim.list",
                "chunky.command.start", "chunky.command.pause", "chunky.command.progress", "chunky.command.world",
                "economyshopgui.eshop.buy", "economyshopgui.eshop.sell",
                "fawe.cancel", "fawe.permpack.basic",
                "libsdisguises.count", "libsdisguises.disguiseplayer", "libsdisguises.selfdisguises",
                "worldedit.*", "worldedit.reload", "worldedit.analysis.count", "worldedit.region.set",
                "worldedit.history.undo", "worldedit.wand", "worldguard.region.flag", "worldguard.region.addowner",
                "essentials.gamemode", "essentials.gamemode.creative", "minecraft.command.ban",
                "minecraft.command.kick", "minecraft.command.gamemode", "minecraft.command.give",
                "bukkit.command.help", "bukkit.command.plugins", "bukkit.command.version", "tab.seevanished",
                "tbp.troll", "placeholderapi.help", "placeholderapi.info", "placeholderapi.parse"
        );
        for (String node : ordinary) {
            if (PluginPermissionAuditPolicy.isSensitive(node)) {
                throw new IllegalStateException("Ordinary ADMIN permission was incorrectly classified as DEV-only: " + node);
            }
        }

        // Changed: wildcard strings themselves are not privileged classifications; only sensitive children are audited.
        for (String wildcard : List.of("chunky.*", "economyshopgui.eshop.*", "fawe.*", "grim.*",
                "libsdisguises.*", "tbp.*", "worldedit.*")) {
            if (PluginPermissionAuditPolicy.isSensitive(wildcard)) {
                throw new IllegalStateException("Wildcard must be evaluated against its individual registered children: " + wildcard);
            }
        }

        // Changed: verify exact, namespace wildcard, and global wildcard matching used by grant resolution.
        if (!PluginPermissionAuditPolicy.matchesPermissionPattern("*", "worldedit.wand")
                || !PluginPermissionAuditPolicy.matchesPermissionPattern("worldedit.*", "worldedit.region.set")
                || !PluginPermissionAuditPolicy.matchesPermissionPattern("luckperms.*", "luckperms.user.parent.add")
                || PluginPermissionAuditPolicy.matchesPermissionPattern("worldedit.*", "essentials.gamemode")
                || PluginPermissionAuditPolicy.permissionPatternSpecificity("worldedit.region.set")
                    <= PluginPermissionAuditPolicy.permissionPatternSpecificity("worldedit.*")) {
            throw new IllegalStateException("Permission wildcard matching/specificity did not resolve correctly.");
        }

        // Changed: a global DEV wildcard covers registered default-denied plugin nodes, while exact false grants still win.
        var devGrantPatterns = List.of(
                new PluginPermissionAuditPolicy.GrantPattern("*", true, 12),
                new PluginPermissionAuditPolicy.GrantPattern("lpc.muted", false, 12),
                new PluginPermissionAuditPolicy.GrantPattern("azzamcore.moderation.bypass", false, 12)
        );
        if (!PluginPermissionAuditPolicy.winningGrant(devGrantPatterns, "bukkit.command.plugins").orElseThrow().value()
                || !PluginPermissionAuditPolicy.winningGrant(devGrantPatterns, "chunky.command.debug").orElseThrow().value()
                || PluginPermissionAuditPolicy.winningGrant(devGrantPatterns, "lpc.muted").orElseThrow().value()
                || PluginPermissionAuditPolicy.winningGrant(devGrantPatterns, "azzamcore.moderation.bypass").orElseThrow().value()) {
            throw new IllegalStateException("DEV global wildcard coverage or explicit false precedence is incorrect.");
        }

        // Build 13 regression: remove exact stale nodes but narrowly deny retired nodes covered by broad default wildcards.
        var defaultGrants = List.of(
                new PluginPermissionAuditPolicy.GrantPattern("worldedit.*", true, 0, "default"),
                new PluginPermissionAuditPolicy.GrantPattern("fawe.worldguard", false, 0, "default"),
                new PluginPermissionAuditPolicy.GrantPattern("fawe.worldguard.member", true, 0, "default")
        );
        if (!PluginPermissionAuditPolicy.legacyDefaultFaweRemediationCommands(defaultGrants)
                .equals(List.of("lp group default permission set worldedit.replacenear false",
                        "lp group default permission unset fawe.worldguard.member"))) {
            throw new IllegalStateException("Build 13 must preserve broad wildcards, remove exact stale grants and respect more-specific denials.");
        }

        if (!PluginPermissionAuditPolicy.isExplicitlyDeniedForDev("lpc.muted")
                || !PluginPermissionAuditPolicy.isExplicitlyDeniedForDev("azzamcore.moderation.bypass")
                || PluginPermissionAuditPolicy.isExplicitlyDeniedForDev("essentials.kick")) {
            throw new IllegalStateException("DEV's two explicit hierarchy denials changed unexpectedly.");
        }
        System.out.println("Plugin permission audit policy self-test passed (exact DEV-only allowlist; Grim alerts, WorldEdit and ordinary ADMIN access preserved).");
    }
}

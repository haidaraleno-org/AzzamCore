package id.azzam.server.core.rank;

import java.util.List;
import java.util.Set;

/** Dependency-free tests for per-rank audit grouping and inheritance-aware de-duplication. */
public final class RankPermissionAuditSummarySelfTest {
    private RankPermissionAuditSummarySelfTest() {}

    public static void main(String[] args) {
        List<PluginPermissionAuditPolicy.GrantPattern> effective = List.of(
                new PluginPermissionAuditPolicy.GrantPattern("jobs.use", true, 0, "default"),
                new PluginPermissionAuditPolicy.GrantPattern("essentials.mail", true, 0, "default"),
                new PluginPermissionAuditPolicy.GrantPattern("auctionhouse.rank.vip", true, 1, "vip"),
                new PluginPermissionAuditPolicy.GrantPattern("commandwhitelist.group.vip", true, 1, "vip")
        );
        List<PluginPermissionAuditPolicy.GrantPattern> direct = List.of(
                // Changed: simulate a redundant direct grant that the parent already supplies.
                new PluginPermissionAuditPolicy.GrantPattern("jobs.use", true, 1, "vip"),
                new PluginPermissionAuditPolicy.GrantPattern("auctionhouse.rank.vip", true, 1, "vip"),
                new PluginPermissionAuditPolicy.GrantPattern("commandwhitelist.group.vip", true, 1, "vip")
        );
        var result = RankPermissionAuditSummary.evaluate("vip",
                List.of("jobs.use", "essentials.mail", "auctionhouse.rank.vip", "commandwhitelist.group.vip", "essentials.near", "essentials.near"),
                Set.of("jobs.use", "essentials.mail"), effective, direct,
                Set.of("commandwhitelist.group.vip"));
        if (!result.missingPermissions().equals(List.of("essentials.near"))) {
            throw new IllegalStateException("The audit must only report the unique missing VIP permission: " + result.missingPermissions());
        }
        if (!result.inheritedPermissionsBySource().getOrDefault("default", List.of())
                    .equals(List.of("essentials.mail", "jobs.use"))
                || !result.redundantDirectGrants().equals(List.of("jobs.use"))) {
            throw new IllegalStateException("Parent permissions must be summarized under INHERITANCE and duplicate direct child nodes identified for removal.");
        }

        // Changed: prove a parent's LuckPerms wildcard also satisfies and de-duplicates a child's exact permission node.
        var wildcardInherited = RankPermissionAuditSummary.evaluate("vipplus",
                List.of("jobs.command.browse"), Set.of("jobs.command.browse"),
                List.of(new PluginPermissionAuditPolicy.GrantPattern("jobs.*", true, 0, "default")),
                List.of(new PluginPermissionAuditPolicy.GrantPattern("jobs.command.browse", true, 2, "vipplus")),
                Set.of());
        if (!wildcardInherited.inheritedPermissionsBySource().getOrDefault("default", List.of())
                    .equals(List.of("jobs.command.browse"))
                || !wildcardInherited.redundantDirectGrants().equals(List.of("jobs.command.browse"))) {
            throw new IllegalStateException("Wildcard parent inheritance must suppress duplicate child permission nodes.");
        }
        String formatted = RankPermissionAuditSummary.formatMissing("vip", result.missingPermissions());
        if (!formatted.equals("vip: missing permissions (copy-ready, comma-separated): essentials.near.")) {
            throw new IllegalStateException("Missing permissions must render as one copy-ready comma-separated rank line: " + formatted);
        }
        String inheritance = RankPermissionAuditSummary.formatInheritance("vip", List.of("default"), result);
        if (!inheritance.contains("[INHERITANCE] vip <- [default]")
                || !inheritance.contains("essentials.mail, jobs.use")
                || !inheritance.contains("Remove duplicate direct grants: jobs.use")) {
            throw new IllegalStateException("Inheritance output must show the exact inherited permission list and removable child duplicates: " + inheritance);
        }

        // Changed: inherited premium utilities must be visible even when the child registry deliberately omits duplicate required-permission entries.
        var premiumInheritance = RankPermissionAuditSummary.evaluate("mvpplus",
                List.of("essentials.repair"), Set.of("essentials.mail", "jobs.use", "essentials.feed", "essentials.heal"),
                List.of(
                        new PluginPermissionAuditPolicy.GrantPattern("essentials.mail", true, 0, "default"),
                        new PluginPermissionAuditPolicy.GrantPattern("jobs.*", true, 0, "default"),
                        new PluginPermissionAuditPolicy.GrantPattern("essentials.feed", true, 3, "mvp"),
                        new PluginPermissionAuditPolicy.GrantPattern("essentials.heal", true, 3, "mvp"),
                        new PluginPermissionAuditPolicy.GrantPattern("essentials.repair", true, 4, "mvpplus")),
                List.of(new PluginPermissionAuditPolicy.GrantPattern("essentials.repair", true, 4, "mvpplus")), Set.of());
        if (!premiumInheritance.inheritedPermissionsBySource().getOrDefault("mvp", List.of())
                    .equals(List.of("essentials.feed", "essentials.heal"))
                || !premiumInheritance.inheritedPermissionsBySource().getOrDefault("default", List.of())
                    .equals(List.of("essentials.mail", "jobs.use"))) {
            throw new IllegalStateException("Premium /heal and /feed and common /mail must be shown once in child INHERITANCE output without duplicate child registry nodes.");
        }

        // Changed: prove missing MVP recovery commands are grouped once at their owning rank, not repeated for MVP+ and higher.
        var missingMvpRecovery = RankPermissionAuditSummary.evaluate("mvp",
                List.of("essentials.feed", "essentials.heal"), Set.of(), List.of(), List.of(), Set.of());
        if (!missingMvpRecovery.missingPermissions().equals(List.of("essentials.feed", "essentials.heal"))
                || !RankPermissionAuditSummary.formatMissing("mvp", missingMvpRecovery.missingPermissions())
                    .equals("mvp: missing permissions (copy-ready, comma-separated): essentials.feed, essentials.heal.")) {
            throw new IllegalStateException("Missing premium /feed and /heal grants must appear once as a copy-ready MVP permission list.");
        }
        var childRecoveryInheritance = RankPermissionAuditSummary.evaluate("mvpplus",
                List.of(), Set.of("essentials.feed", "essentials.heal"),
                List.of(new PluginPermissionAuditPolicy.GrantPattern("essentials.feed", true, 3, "mvp"),
                        new PluginPermissionAuditPolicy.GrantPattern("essentials.heal", true, 3, "mvp")),
                List.of(), Set.of());
        String recoveryInheritance = RankPermissionAuditSummary.formatInheritance("mvpplus", List.of("mvp"), childRecoveryInheritance);
        if (!childRecoveryInheritance.missingPermissions().isEmpty()
                || !recoveryInheritance.contains("essentials.feed, essentials.heal")) {
            throw new IllegalStateException("MVP+ and higher must inherit /feed and /heal from MVP without duplicate direct grants or missing-permission issues.");
        }

        // Changed: a required child node is still missing when it exists only on a parent but the plugin requires a direct group toggle.
        var directOnly = RankPermissionAuditSummary.evaluate("vip",
                List.of("commandwhitelist.group.vip"), Set.of("commandwhitelist.group.vip"),
                List.of(new PluginPermissionAuditPolicy.GrantPattern("commandwhitelist.group.vip", true, 0, "default")),
                List.of(), Set.of("commandwhitelist.group.vip"));
        if (!directOnly.missingPermissions().equals(List.of("commandwhitelist.group.vip"))) {
            throw new IllegalStateException("CommandWhitelist rank activation must remain a direct group permission.");
        }

        // Changed: an inherited missing requirement is surfaced once at the rank that owns it, not repeated on descendants.
        var inheritedMissing = RankPermissionAuditSummary.evaluate("vipplus",
                List.of("jobs.use", "essentials.feed"), Set.of("jobs.use"),
                List.of(), List.of(), Set.of());
        if (!inheritedMissing.missingPermissions().equals(List.of("essentials.feed"))
                || inheritedMissing.unresolvedInheritedRequirements() != 1) {
            throw new IllegalStateException("Only the unique missing child permission should be listed; parent-owned gaps are counted as inherited.");
        }
        System.out.println("Rank permission audit summary self-test passed (rank grouping, comma-ready output, inheritance de-duplication, direct-only toggles).");
    }
}

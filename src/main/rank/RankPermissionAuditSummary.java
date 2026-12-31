package azzam.core.rank;


import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Builds copy-ready, per-rank permission fixes while collapsing requirements already owned by parent ranks. */
public final class RankPermissionAuditSummary {
    public record GroupSummary(List<String> missingPermissions,
                               Map<String, List<String>> inheritedPermissionsBySource,
                               List<String> redundantDirectGrants,
                               int unresolvedInheritedRequirements) {}

    private RankPermissionAuditSummary() {}

    public static GroupSummary evaluate(String groupId,
                                        Collection<String> requiredPermissions,
                                        Set<String> ancestorRequiredPermissions,
                                        List<PluginPermissionAuditPolicy.GrantPattern> effectiveGrants,
                                        List<PluginPermissionAuditPolicy.GrantPattern> directGrants,
                                        Set<String> directOnlyPermissions) {
        TreeSet<String> missing = new TreeSet<>();
        TreeMap<String, TreeSet<String>> inherited = new TreeMap<>();
        TreeSet<String> redundantDirect = new TreeSet<>();
        int unresolvedInherited = 0;
        String normalizedGroup = groupId.toLowerCase(java.util.Locale.ROOT);
        List<PluginPermissionAuditPolicy.GrantPattern> ancestorGrants = effectiveGrants.stream()
                .filter(grant -> grant.sourceGroup() != null && !grant.sourceGroup().isBlank()
                        && !grant.sourceGroup().equalsIgnoreCase(normalizedGroup)).toList();

        // show every positively granted ancestor-owned requirement under INHERITANCE, even when a premium child does not repeat it in its own registry list.
        // commandWhitelist group toggles and DEV's global wildcard remain direct-only and are not presented as ordinary inherited rank benefits.
        for (String inheritedRequirement : ancestorRequiredPermissions) {
            if (inheritedRequirement.equals("*") || inheritedRequirement.startsWith("commandwhitelist.group.")) continue;
            Optional<PluginPermissionAuditPolicy.GrantPattern> directOverride =
                    PluginPermissionAuditPolicy.winningGrant(directGrants, inheritedRequirement);
            if (directOverride.isPresent() && !directOverride.get().value()) continue;
            Optional<PluginPermissionAuditPolicy.GrantPattern> parentGrant =
                    PluginPermissionAuditPolicy.winningGrant(ancestorGrants, inheritedRequirement);
            if (parentGrant.isPresent() && parentGrant.get().value()) {
                String source = parentGrant.get().sourceGroup().toLowerCase(java.util.Locale.ROOT);
                inherited.computeIfAbsent(source, ignored -> new TreeSet<>()).add(inheritedRequirement);
            }
        }

        // identify direct child entries already granted by an ancestor, so owners can remove duplicate LuckPerms nodes.
        for (PluginPermissionAuditPolicy.GrantPattern direct : directGrants) {
            if (!direct.value() || directOnlyPermissions.contains(direct.permission())) continue;
            Optional<PluginPermissionAuditPolicy.GrantPattern> parentGrant =
                    PluginPermissionAuditPolicy.winningGrant(ancestorGrants, direct.permission());
            if (parentGrant.isPresent() && parentGrant.get().value()) redundantDirect.add(direct.permission());
        }

        for (String untrustedPermissionText : requiredPermissions) {
            // keep raw permission text separate from its normalized form; audit input is not trusted just because it came from YAML.
            String permission = untrustedPermissionText.toLowerCase(java.util.Locale.ROOT);
            if (directOnlyPermissions.contains(permission)) {
                // commandWhitelist group activation and DEV's '*' must be assigned directly to that group.
                boolean directPositive = directGrants.stream().anyMatch(grant ->
                        grant.permission().equals(permission) && grant.value());
                if (!directPositive) missing.add(permission);
                continue;
            }

            Optional<PluginPermissionAuditPolicy.GrantPattern> winner =
                    PluginPermissionAuditPolicy.winningGrant(effectiveGrants, permission);
            if (winner.isPresent() && winner.get().value()) {
                // record the actual inherited permission names, even when a duplicate child node currently wins by group weight.
                Optional<PluginPermissionAuditPolicy.GrantPattern> parentWinner =
                        PluginPermissionAuditPolicy.winningGrant(ancestorGrants, permission);
                if (parentWinner.isPresent() && parentWinner.get().value()) {
                    String source = parentWinner.get().sourceGroup().toLowerCase(java.util.Locale.ROOT);
                    inherited.computeIfAbsent(source, ignored -> new TreeSet<>()).add(permission);
                }
                continue;
            }

            boolean deniedHere = winner.isPresent()
                    && !winner.get().value()
                    && normalizedGroup.equalsIgnoreCase(winner.get().sourceGroup());
            if (ancestorRequiredPermissions.contains(permission) && !deniedHere) {
                // unresolved parent-owned permissions are reported at the highest rank that owns the requirement.
                unresolvedInherited++;
            } else {
                missing.add(permission);
            }
        }

        // retain deterministic source-group and permission ordering for readable, reproducible audit output.
        TreeMap<String, List<String>> inheritedLists = new TreeMap<>();
        inherited.forEach((source, permissions) -> inheritedLists.put(source, List.copyOf(permissions)));
        return new GroupSummary(List.copyOf(missing), Collections.unmodifiableMap(inheritedLists),
                List.copyOf(redundantDirect), unresolvedInherited);
    }

    public static String formatMissing(String groupId, List<String> permissions) {
        if (permissions == null || permissions.isEmpty()) return "";
        // one comma-separated line can be copied directly into the LuckPerms editor for this rank.
        return groupId + ": missing permissions (copy-ready, comma-separated): " + String.join(", ", permissions) + ".";
    }

    public static String formatInheritance(String groupId, List<String> parents, GroupSummary summary) {
        // list the exact inherited permission nodes rather than only reporting counts, so editors know what not to duplicate.
        StringBuilder output = new StringBuilder("[INHERITANCE] ").append(groupId).append(" <- ").append(parents).append(": ");
        if (summary.inheritedPermissionsBySource().isEmpty()) {
            output.append("no required permission nodes currently resolve from parent grants");
        } else {
            output.append(summary.inheritedPermissionsBySource().entrySet().stream()
                    .map(entry -> entry.getKey() + " (" + entry.getValue().size() + "): " + String.join(", ", entry.getValue()))
                    .collect(java.util.stream.Collectors.joining("; ")));
        }
        output.append("; ").append(summary.unresolvedInheritedRequirements())
                .append(" unresolved parent-owned requirement(s) are reported at their owning rank.");
        if (!summary.redundantDirectGrants().isEmpty()) {
            output.append(" Remove duplicate direct grants: ").append(String.join(", ", summary.redundantDirectGrants())).append('.');
        }
        return output.toString();
    }
}

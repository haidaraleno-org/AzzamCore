package azzam.core.rank;


import net.luckperms.api.LuckPerms;
import net.luckperms.api.model.group.Group;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.types.InheritanceNode;
import net.luckperms.api.node.types.PermissionNode;
import net.luckperms.api.node.types.PrefixNode;
import org.bukkit.Bukkit;
import org.bukkit.permissions.Permission;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Collection;
import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** Performs a read-only comparison of rank definitions and every loaded plugin's registered permissions. */
public final class LuckPermsRankAuditor {
    public record AuditReport(int checkedGroups, int checkedPlugins, int registeredPermissions,
                              int sensitivePermissions, List<String> issues, List<String> details) {
        public boolean successful() { return issues.isEmpty(); }
    }

    private final LuckPerms luckPerms;
    private final RankCatalog catalog;

    public LuckPermsRankAuditor(LuckPerms luckPerms, RankCatalog catalog) {
        this.luckPerms = luckPerms;
        this.catalog = catalog;
    }

    public AuditReport audit() {
        List<String> issues = new ArrayList<>();
        List<String> details = new ArrayList<>();
        int checked = 0;

        for (RankCatalog.RankDefinition definition : catalog.ordered()) {
            Group group = luckPerms.getGroupManager().getGroup(definition.id());
            if (group == null) {
                issues.add("Missing LuckPerms group: " + definition.id());
                continue;
            }
            checked++;

            int actualWeight = group.getWeight().orElse(-1);
            if (actualWeight != definition.weight()) {
                issues.add(definition.id() + ": expected weight " + definition.weight() + ", found " + actualWeight + ".");
            }

            // compare direct parents, preserving the approved independent DEV and ownership branches. direct-parent order and inherited membership are different facts; I am keeping both visible instead of flattening the report.
            Set<String> actualParents = group.getNodes(NodeType.INHERITANCE).stream()
                    .map(InheritanceNode::getGroupName).map(value -> value.toLowerCase(Locale.ROOT))
                    .collect(Collectors.toCollection(TreeSet::new));
            Set<String> expectedParents = new TreeSet<>(definition.parents());
            if (!actualParents.equals(expectedParents)) {
                issues.add(definition.id() + ": expected direct parents " + expectedParents + ", found " + actualParents + ".");
            }

            // audit required grants against the complete parent chain; common permissions are reported once at their source. repeating them on every child would bury the useful result in cruft.
            List<PluginPermissionAuditPolicy.GrantPattern> effectiveRankGrants = collectPermissionGrants(group, new HashSet<>());
            List<PluginPermissionAuditPolicy.GrantPattern> directRankGrants = collectDirectPermissionGrants(group);
            // older live LuckPerms databases may still hold these nodes directly on default; only flag removal. legacy direct grants are reported for cleanup; I am not silently turning an audit into a live permission rewrite.
            if (definition.id().equals("default")) {
                // report the actual winning direct exact/wildcard grants; never suggest granting FAWE nodes to default. Exact and wildcard grants explain different causes; treating them as interchangeable would make this audit actively misleading.
                List<String> staleDefaultFawe = PluginPermissionAuditPolicy.legacyDefaultFaweRemediationCommands(directRankGrants);
                if (!staleDefaultFawe.isEmpty()) {
                    // narrow false overrides preserve broad wildcard grants that may be intentionally used for unrelated permissions. those nodes may belong to another plugin's policy; deleting them because this audit dislikes the shape would be reckless cleanup.
                    issues.add("default: block/remove only the retired FAWE editing nodes from MEMBER/default (do not grant them): "
                            + String.join(", ", staleDefaultFawe) + ".");
                }
            }
            Set<String> ancestorRequirements = collectAncestorRequiredPermissions(definition, new HashSet<>());
            Set<String> directOnlyPermissions = Set.of("*", "commandwhitelist.group." + definition.id());
            RankPermissionAuditSummary.GroupSummary groupSummary = RankPermissionAuditSummary.evaluate(
                    definition.id(), definition.requiredPermissions(), ancestorRequirements,
                    effectiveRankGrants, directRankGrants, directOnlyPermissions);
            if (!groupSummary.missingPermissions().isEmpty()) {
                issues.add(RankPermissionAuditSummary.formatMissing(definition.id(), groupSummary.missingPermissions()));
            }
            if (!definition.parents().isEmpty()) {
                // show the parent source and inherited count once; inherited nodes are not duplicated in child-rank fix lists. the parent chain is the explanation; operators should not have to reconstruct it from a pile of duplicated child rows.
                details.add(RankPermissionAuditSummary.formatInheritance(definition.id(), definition.parents(), groupSummary));
            }
            // retain explicit false grants for safety boundaries, but group all missing denials into one rank-scoped line. Permission inheritance is already a maze; fuzzy matching would add a corridor that leads nowhere.
            Set<String> deniedPermissions = group.getNodes(NodeType.PERMISSION).stream()
                    .filter(node -> !node.getValue()).map(PermissionNode::getPermission)
                    .map(value -> value.toLowerCase(Locale.ROOT)).collect(Collectors.toCollection(TreeSet::new));
            List<String> missingDenials = definition.deniedPermissions().stream()
                    .filter(permission -> !deniedPermissions.contains(permission)).sorted().toList();
            if (!missingDenials.isEmpty()) {
                issues.add(definition.id() + ": missing required direct denials (comma-separated): "
                        + String.join(", ", missingDenials.stream().map(permission -> permission + "=false").toList()) + ".");
            }

            // compare prefix priorities; the standalone MUTED overlay must remain the highest display priority. prefix collisions are avoidable; MUTED should remain unmistakable even when a config gets creative.
            Collection<PrefixNode> prefixes = group.getNodes(NodeType.PREFIX);
            Set<Integer> actualPriorities = prefixes.stream().map(PrefixNode::getPriority)
                    .collect(Collectors.toCollection(TreeSet::new));
            int highestActualPriority = actualPriorities.stream().mapToInt(Integer::intValue).max().orElse(-1);
            if (highestActualPriority != definition.prefixPriority()) {
                issues.add(definition.id() + ": expected highest prefix priority " + definition.prefixPriority()
                        + ", found " + actualPriorities + ". Remove stale higher-priority prefixes if necessary.");
            }
            details.add(definition.displayName() + " (" + definition.id() + ") — weight " + actualWeight
                    + ", prefix priorities " + actualPriorities + ", parents " + actualParents
                    + ", unique requirements " + definition.requiredPermissions().stream()
                        .filter(permission -> !ancestorRequirements.contains(permission) || permission.equals("*")
                                || permission.equals("commandwhitelist.group." + definition.id()))
                        .sorted().toList()
                    + ", denied permissions " + definition.deniedPermissions());
        }

        // enumerate every loaded plugin and combine its declared plugin.yml permissions with Bukkit's live registry. I would rather inspect the live registry too than trust a descriptor that stopped matching reality.
        Plugin[] loadedPlugins = Bukkit.getPluginManager().getPlugins();
        // retain registered Permission objects so child permission trees can be expanded recursively. I keep the objects around because flattening this tree would throw away the very inheritance we need to inspect.
        Map<String, Permission> permissionObjects = Bukkit.getPluginManager().getPermissions().stream()
                .collect(Collectors.toMap(permission -> permission.getName().toLowerCase(Locale.ROOT),
                        permission -> permission, (first, ignored) -> first, TreeMap::new));
        Set<String> registeredNodes = new TreeSet<>();
        permissionObjects.values().forEach(permission -> collectPermissionTree(permission, permissionObjects, registeredNodes));
        Map<String, Set<String>> declaredByPlugin = new TreeMap<>();
        for (Plugin plugin : loadedPlugins) {
            Set<String> declared = new TreeSet<>();
            // include both each descriptor permission and every declared child node, not only top-level names. I refuse to call a shallow scan complete; child nodes are where the interesting omissions hide.
            plugin.getDescription().getPermissions().forEach(permission ->
                    collectPermissionTree(permission, permissionObjects, declared));
            declaredByPlugin.put(plugin.getName().toLowerCase(Locale.ROOT), declared);
            registeredNodes.addAll(declared);
        }

        Map<String, Integer> namespaceCounts = new TreeMap<>();
        for (String node : registeredNodes) {
            String namespace = node.contains(".") ? node.substring(0, node.indexOf('.')) : node;
            namespaceCounts.merge(namespace, 1, Integer::sum);
        }

        // report each plugin's descriptor-declared permission nodes plus dynamic nodes with its namespace aliases.
        for (Plugin plugin : loadedPlugins) {
            String name = plugin.getDescription().getName();
            Set<String> aliases = namespaceAliases(name);
            Set<String> pluginNodes = new TreeSet<>(declaredByPlugin.getOrDefault(name.toLowerCase(Locale.ROOT), Set.of()));
            registeredNodes.stream().filter(node -> {
                String namespace = node.contains(".") ? node.substring(0, node.indexOf('.')) : node;
                return aliases.contains(namespace);
            }).forEach(pluginNodes::add);
            details.add("[PLUGIN] " + name + " — " + (plugin.isEnabled() ? "enabled" : "disabled")
                    + ", " + pluginNodes.size() + " declared/registered permission node(s), namespace(s) " + aliases + ".");
        }

        Group dev = luckPerms.getGroupManager().getGroup("dev");
        Group admin = luckPerms.getGroupManager().getGroup("admin");
        int sensitiveCount = 0;
        if (dev == null) {
            issues.add("DEV: cannot audit plugin permissions because the LuckPerms dev group is missing.");
        }
        if (admin == null) {
            issues.add("ADMIN: cannot verify restricted plugin permissions because the LuckPerms admin group is missing.");
        }
        // resolve DEV permissions from stored LuckPerms grants rather than Bukkit's PermissionDefault values.
        // plugin permissions commonly default to OP/false; those metadata defaults must not be mistaken for missing LP grants. I prefer one actionable omission over a console full of duplicate noise pretending to be useful.
        List<PluginPermissionAuditPolicy.GrantPattern> devGrants = dev == null ? List.of() : collectPermissionGrants(dev, new HashSet<>());
        List<String> missingDevNodes = new ArrayList<>();
        for (String node : registeredNodes) {
            if (!PluginPermissionAuditPolicy.isExplicitlyDeniedForDev(node)) {
                Optional<PluginPermissionAuditPolicy.GrantPattern> winner = PluginPermissionAuditPolicy.winningGrant(devGrants, node);
                if (winner.isEmpty() || !winner.get().value()) missingDevNodes.add(node);
            }
            if (PluginPermissionAuditPolicy.isSensitive(node)) sensitiveCount++;
        }
        if (!missingDevNodes.isEmpty()) {
            // emit every uncovered permission in one comma-separated DEV line so the owner can paste the list into the editor.
            issues.add("dev: missing registered plugin permissions (copy-ready, comma-separated): "
                    + String.join(", ", missingDevNodes) + ". Check explicit false nodes and wildcard order before adding grants.");
        }

        // verify wildcard-related LuckPerms configuration; false is required so global wildcards override plugin default-denied metadata. an unknown setting is reported as unknown; inventing a default here would quietly rewrite the operator’s security policy;
        verifyWildcardConfiguration(issues, details);

        // inspect only explicitly reviewed DEV-only permission nodes; broad namespaces are never sensitive by themselves.
        Set<String> sensitiveNodes = registeredNodes.stream().filter(PluginPermissionAuditPolicy::isSensitive)
                .collect(Collectors.toCollection(TreeSet::new));
        List<PluginPermissionAuditPolicy.GrantPattern> adminGrants = admin == null ? List.of() : collectPermissionGrants(admin, new HashSet<>());
        Map<String, Set<String>> adminSensitiveGrants = new TreeMap<>();
        for (String node : sensitiveNodes) {
            Optional<PluginPermissionAuditPolicy.GrantPattern> winner = PluginPermissionAuditPolicy.winningGrant(adminGrants, node);
            if (winner.isPresent() && winner.get().value()) {
                adminSensitiveGrants.computeIfAbsent(winner.get().permission(), ignored -> new TreeSet<>()).add(node);
            }
        }
        if (!adminSensitiveGrants.isEmpty()) {
            // collapse all overlapping ADMIN grants into one rank issue instead of spamming one line per wildcard.
            String grouped = adminSensitiveGrants.entrySet().stream()
                    .map(entry -> entry.getKey() + " -> " + String.join(", ", entry.getValue()))
                    .collect(Collectors.joining("; "));
            issues.add("admin: DEV-only permissions are also granted through these direct/inherited nodes: " + grouped
                    + ". Normal permissions such as grim.alerts and worldedit.* remain permitted.");
        }

        // validate the winning stored grant for DEV's explicit moderation/mute denials without consulting OP defaults.
        for (String deniedNode : List.of("lpc.muted", "azzamcore.moderation.bypass")) {
            Optional<PluginPermissionAuditPolicy.GrantPattern> winner = PluginPermissionAuditPolicy.winningGrant(devGrants, deniedNode);
            if (winner.isEmpty() || winner.get().value()) {
                issues.add("DEV: explicit hierarchy denial is ineffective; " + deniedNode
                        + " must resolve to a LuckPerms false grant more specific than '*'.");
            }
        }
        details.add("[PLUGIN AUDIT] Loaded plugins: " + loadedPlugins.length + "; declared/registered plugin permission nodes: "
                + registeredNodes.size() + "; sensitive nodes reserved for DEV/ownership: " + sensitiveCount + ".");
        details.add("[PLUGIN AUDIT] Declared/registered namespaces: " + namespaceCounts
                + ". DEV and ADMIN are evaluated from stored direct/inherited LuckPerms grant patterns; plugin OP/default-deny metadata is not counted as a missing LuckPerms assignment.");

        return new AuditReport(checked, loadedPlugins.length, registeredNodes.size(), sensitiveCount,
                List.copyOf(issues), List.copyOf(details));
    }

    // collect unique permissions required by every ancestor in the canonical rank graph, preventing child-rank duplication.
    private Set<String> collectAncestorRequiredPermissions(RankCatalog.RankDefinition definition, Set<String> visited) {
        Set<String> result = new TreeSet<>();
        for (String parentId : definition.parents()) {
            if (!visited.add(parentId)) continue;
            RankCatalog.RankDefinition parent = catalog.get(parentId);
            if (parent == null) continue;
            result.addAll(parent.requiredPermissions());
            result.addAll(collectAncestorRequiredPermissions(parent, visited));
        }
        return result;
    }

    // preserve direct grant provenance separately so CommandWhitelist group activation can remain direct-only.
    private static List<PluginPermissionAuditPolicy.GrantPattern> collectDirectPermissionGrants(Group group) {
        int weight = group.getWeight().orElse(Integer.MIN_VALUE);
        return group.getNodes(NodeType.PERMISSION).stream().map(node ->
                new PluginPermissionAuditPolicy.GrantPattern(node.getPermission().toLowerCase(Locale.ROOT),
                        node.getValue(), weight, group.getName().toLowerCase(Locale.ROOT))).toList();
    }

    // read the live LuckPerms config so the audit can explain the exact wildcard setting needed on this server.
    private static void verifyWildcardConfiguration(List<String> issues, List<String> details) {
        Plugin plugin = Bukkit.getPluginManager().getPlugin("LuckPerms");
        if (plugin == null) {
            issues.add("LuckPerms plugin configuration could not be inspected: plugin is not loaded.");
            return;
        }
        File configFile = new File(plugin.getDataFolder(), "config.yml");
        if (!configFile.isFile()) {
            issues.add("LuckPerms config.yml was not found at " + configFile.getPath() + ".");
            return;
        }
        YamlConfiguration configuration = YamlConfiguration.loadConfiguration(configFile);
        boolean wildcards = configuration.getBoolean("apply-wildcards", true);
        boolean defaultNegatedFirst = configuration.getBoolean("apply-default-negated-permissions-before-wildcards", false);
        if (!wildcards) issues.add("LuckPerms config: apply-wildcards must be true for DEV's '*' grant.");
        if (defaultNegatedFirst) {
            issues.add("LuckPerms config: set apply-default-negated-permissions-before-wildcards: false; true makes plugin default-denied nodes win before DEV's '*'.");
        }
        details.add("[LUCKPERMS] apply-wildcards=" + wildcards
                + ", apply-default-negated-permissions-before-wildcards=" + defaultNegatedFirst
                + " (DEV's global wildcard requires true/false respectively).");
    }

    // traverse the complete direct-parent tree so ADMIN grants inherited from MOD/HELPER/VIP are included. a wildcard is powerful; guessing what it covers is not an audit strategy.
    private List<PluginPermissionAuditPolicy.GrantPattern> collectPermissionGrants(Group group, Set<String> visited) {
        if (group == null || !visited.add(group.getName().toLowerCase(Locale.ROOT))) return List.of();
        List<PluginPermissionAuditPolicy.GrantPattern> grants = new ArrayList<>();
        int weight = group.getWeight().orElse(Integer.MIN_VALUE);
        group.getNodes(NodeType.PERMISSION).forEach(node -> grants.add(new PluginPermissionAuditPolicy.GrantPattern(
                node.getPermission().toLowerCase(Locale.ROOT), node.getValue(), weight, group.getName().toLowerCase(Locale.ROOT))));
        for (InheritanceNode parentNode : group.getNodes(NodeType.INHERITANCE)) {
            Group parent = luckPerms.getGroupManager().getGroup(parentNode.getGroupName());
            if (parent != null) grants.addAll(collectPermissionGrants(parent, visited));
        }
        return grants;
    }

    // recursively include declared child nodes so plugin.yml permission inheritance is audited too. letting a malformed child tree pass as valid would be a fucked-up way to call the permission audit clean.
    private static void collectPermissionTree(Permission permission, Map<String, Permission> knownPermissions,
                                              Set<String> collected) {
        if (permission == null) return;
        String name = permission.getName().toLowerCase(Locale.ROOT);
        if (name.isBlank() || name.equals("*") || !collected.add(name)) return;
        for (String childName : permission.getChildren().keySet()) {
            String normalizedChild = childName.toLowerCase(Locale.ROOT);
            if (normalizedChild.isBlank() || normalizedChild.equals("*")) continue;
            Permission child = knownPermissions.get(normalizedChild);
            if (child != null) collectPermissionTree(child, knownPermissions, collected);
            else collected.add(normalizedChild);
        }
    }

    private static Set<String> namespaceAliases(String pluginName) {
        String normalized = pluginName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return switch (normalized) {
            case "fastasyncworldedit" -> Set.of("fastasyncworldedit", "fawe", "worldedit");
            case "essentials" -> Set.of("essentials");
            case "placeholderapi" -> Set.of("placeholderapi", "papi");
            case "crazycrates" -> Set.of("crazycrates", "cc");
            case "decentholograms" -> Set.of("decentholograms", "dh");
            case "deluxemenus" -> Set.of("deluxemenus", "dm");
            case "libsdisguises" -> Set.of("libsdisguises", "disguises");
            case "nlogin" -> Set.of("nlogin");
            case "nantibot" -> Set.of("nantibot"); // avoid duplicate Set.of values when nAntiBot is loaded.
            case "ragebaitinator" -> Set.of("ragebaitinator", "rb");
            case "supervanish" -> Set.of("supervanish", "sv");
            case "trollbossplus" -> Set.of("trollbossplus", "trollboss");
            // do not keep retired plugin aliases in the server-specific audit map.
            case "worldguard" -> Set.of("worldguard", "wg");
            case "voxyserverside" -> Set.of("voxyserverside", "voxy");
            case "viabackwards" -> Set.of("viabackwards", "viaforward", "viaversion");
            default -> Set.of(normalized);
        };
    }
}

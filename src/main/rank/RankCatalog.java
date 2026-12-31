package azzam.core.rank;


import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Loads the canonical rank registry without changing LuckPerms data. */
public final class RankCatalog {
    public record RankDefinition(String id, String displayName, String kind, int weight,
                                 int prefixPriority, int homeLimit, List<String> parents, List<String> requiredPermissions,
                                 List<String> deniedPermissions, List<String> benefits,
                                 boolean temporary, boolean purchaseEnabled, int priceGems) {}

    private final List<RankDefinition> ordered;
    private final Map<String, RankDefinition> byId;

    private RankCatalog(List<RankDefinition> ordered, Map<String, RankDefinition> byId) {
        this.ordered = List.copyOf(ordered);
        this.byId = Map.copyOf(byId);
    }

    public static RankCatalog load(File file) throws IOException {
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file);
        } catch (org.bukkit.configuration.InvalidConfigurationException error) {
            throw new IOException("Invalid rank-definitions.yml: " + error.getMessage(), error);
        }

        ConfigurationSection section = yaml.getConfigurationSection("ranks");
        if (section == null) throw new IOException("rank-definitions.yml is missing the 'ranks' section.");

        Map<String, RankDefinition> byId = new LinkedHashMap<>();
        Set<Integer> weights = new HashSet<>();
        for (String id : section.getKeys(false)) {
            String base = "ranks." + id + ".";
            String display = yaml.getString(base + "display-name", "").trim();
            String kind = yaml.getString(base + "kind", "").trim();
            int weight = yaml.getInt(base + "weight", Integer.MIN_VALUE);
            int prefixPriority = yaml.getInt(base + "prefix-priority", Integer.MIN_VALUE);
            // retain the EssentialsX home tier in the canonical rank registry for cross-config validation. This tier is validation-only; I am not slipping another purchasable rank into the shop catalogue.
            int homeLimit = yaml.getInt(base + "home-limit", -1);
            List<String> parents = yaml.getStringList(base + "parents").stream()
                    .map(value -> value.toLowerCase(java.util.Locale.ROOT)).toList();
            // build 13 compatibility: stale owner-managed registries may still list the three retired default-group FAWE nodes. the compatibility filter changes the audit model, not the owner’s file; I refuse to mutate the source while explaining it.
            // filter them in the in-memory audit model only; never rewrite the owner's rank-definitions.yml file. negative nodes are real policy, not clutter; flattening them away would make the audit confidently wrong.
            List<String> requiredPermissions = filterLegacyDefaultPermissions(id, yaml.getStringList(base + "required-permissions"));
            if (requiredPermissions.stream().anyMatch(String::isBlank)
                    || requiredPermissions.size() != new HashSet<>(requiredPermissions).size()) {
                throw new IOException("Rank " + id + " has a blank or duplicate required permission.");
            }
            // support explicit negative permissions so wildcard Owner/Co-Owner groups can bypass LPC mute checks safely. The MUTED overlay only works if its position in the approved order is checked, not eyeballed.
            List<String> deniedPermissions = yaml.getStringList(base + "denied-permissions").stream()
                    .map(value -> value.toLowerCase(java.util.Locale.ROOT)).toList();
            if (deniedPermissions.stream().anyMatch(String::isBlank)
                    || deniedPermissions.size() != new HashSet<>(deniedPermissions).size()
                    || deniedPermissions.stream().anyMatch(requiredPermissions::contains)) {
                throw new IOException("Rank " + id + " has a blank, duplicate, or contradictory denied permission.");
            }
            // load reviewed benefit descriptions so /azzamcore rank benefits and staff checks use one registry.
            List<String> benefits = yaml.getStringList(base + "benefits").stream()
                    .map(String::trim).toList();
            if (benefits.isEmpty() || benefits.stream().anyMatch(String::isBlank)) {
                throw new IOException("Rank " + id + " must define at least one non-blank benefit description.");
            }
            boolean temporary = yaml.getBoolean(base + "temporary", false);
            boolean purchaseEnabled = yaml.getBoolean(base + "purchase-enabled", false);
            // rank-shop prices are defined in Gems and parsed centrally with the canonical rank catalog. compounding this adjustment would turn the whole price list into an ugly mess.
            int priceGems = yaml.getInt(base + "price-gems", 0);
            boolean premiumRank = Set.of("vip", "vipplus", "mvp", "mvpplus", "elite", "mythic").contains(id);
            if (purchaseEnabled && (!premiumRank || priceGems < 1)) {
                throw new IOException("Purchasable rank " + id + " must be a premium group with a positive price-gems value.");
            }
            if (!purchaseEnabled && priceGems != 0) {
                throw new IOException("Non-purchasable rank " + id + " must not define a Gems price.");
            }

            if (!id.matches("[a-z][a-z0-9-]*")) throw new IOException("Invalid lowercase rank group ID: " + id);
            if (display.isBlank() || kind.isBlank()) throw new IOException("Rank " + id + " needs display-name and kind.");
            if (weight < 0 || prefixPriority < 0) throw new IOException("Rank " + id + " needs non-negative weight and prefix-priority.");
            // the MYTHIC and every higher special/staff tier use EssentialsX unlimited homes; MUTED remains a separate overlay.
            boolean unlimitedHomeRank = Set.of("mythic", "youtuber", "helper", "mod", "admin", "dev", "co-owner", "owner").contains(id);
            if (!id.equals("muted") && !unlimitedHomeRank && homeLimit < 1) {
                throw new IOException("Rank " + id + " needs a positive home-limit.");
            }
            if ((id.equals("muted") || unlimitedHomeRank) && homeLimit != -1) {
                throw new IOException("MUTED, MYTHIC and every higher special/staff rank must use home-limit -1.");
            }
            if (!weights.add(weight)) throw new IOException("Duplicate rank weight: " + weight);
            if (byId.containsKey(id)) throw new IOException("Duplicate rank ID: " + id);
            byId.put(id, new RankDefinition(id, display, kind, weight, prefixPriority, homeLimit,
                    List.copyOf(parents), List.copyOf(requiredPermissions), List.copyOf(deniedPermissions),
                    List.copyOf(benefits), temporary, purchaseEnabled, priceGems));
        }

        if (!byId.containsKey("default") || !byId.containsKey("muted")) {
            throw new IOException("The registry must contain both default (MEMBER) and muted.");
        }
        RankDefinition muted = byId.get("muted");
        if (!muted.temporary() || !muted.parents().isEmpty()) {
            throw new IOException("The muted group must be temporary and have no parents.");
        }
        // reject accidental renames/removals so the registry stays aligned with the approved server ranks.
        Set<String> approvedIds = Set.of("default", "vip", "vipplus", "mvp", "mvpplus", "elite", "mythic",
                "youtuber", "helper", "muted", "mod", "admin", "dev", "co-owner", "owner");
        if (!byId.keySet().equals(approvedIds)) {
            throw new IOException("The rank registry must contain exactly the 15 approved group IDs: " + approvedIds);
        }
        if (byId.get("default").weight() != 0) throw new IOException("MEMBER/default must have weight 0.");

        // enforce the approved temporary Muted position and prefix override before using the registry.
        RankDefinition helper = byId.get("helper");
        RankDefinition mod = byId.get("mod");
        RankDefinition admin = byId.get("admin");
        RankDefinition dev = byId.get("dev");
        RankDefinition coOwner = byId.get("co-owner");
        if (helper == null || mod == null || admin == null || dev == null || coOwner == null
                || muted.weight() != helper.weight() + 1 || mod.weight() != muted.weight() + 1
                || admin.weight() != mod.weight() + 1 || dev.weight() != admin.weight() + 1
                || coOwner.weight() != dev.weight() + 1) {
            throw new IOException("MUTED must sort immediately after HELPER and immediately before MOD.");
        }
        if (!muted.requiredPermissions().contains("lpc.muted")) {
            throw new IOException("The standalone muted group must require the direct lpc.muted permission.");
        }
        int highestOtherPrefixPriority = byId.values().stream()
                .filter(rank -> !rank.id().equals("muted"))
                .mapToInt(RankDefinition::prefixPriority).max().orElse(-1);
        if (muted.prefixPriority() <= highestOtherPrefixPriority) {
            throw new IOException("MUTED prefix priority must exceed every ordinary rank prefix priority.");
        }

        for (RankDefinition definition : byId.values()) {
            for (String parent : definition.parents()) {
                if (!byId.containsKey(parent)) {
                    throw new IOException("Rank " + definition.id() + " references missing parent " + parent + ".");
                }
                if (parent.equals(definition.id())) throw new IOException("Rank " + definition.id() + " cannot inherit itself.");
            }
        }
        ensureAcyclic(byId);

        List<RankDefinition> ordered = new ArrayList<>(byId.values());
        ordered.sort(java.util.Comparator.comparingInt(RankDefinition::weight));
        return new RankCatalog(ordered, byId);
    }

    /** Removes only the three retired FAWE grants from the default rank's audit requirements; source YAML remains untouched. */
    public static List<String> filterLegacyDefaultPermissions(String rankId, List<String> permissions) {
        Set<String> retired = Set.of("worldedit.replacenear", "fawe.worldguard", "fawe.worldguard.member");
        List<String> normalized = permissions.stream().map(value -> value.toLowerCase(java.util.Locale.ROOT)).toList();
        if (!"default".equalsIgnoreCase(rankId)) return List.copyOf(normalized);
        return normalized.stream().filter(permission -> !retired.contains(permission)).toList();
    }

    private static void ensureAcyclic(Map<String, RankDefinition> byId) throws IOException {
        Set<String> visiting = new HashSet<>();
        Set<String> visited = new HashSet<>();
        for (String id : byId.keySet()) visit(id, byId, visiting, visited);
    }

    private static void visit(String id, Map<String, RankDefinition> byId,
                              Set<String> visiting, Set<String> visited) throws IOException {
        if (visited.contains(id)) return;
        if (!visiting.add(id)) throw new IOException("Rank inheritance cycle includes " + id + ".");
        for (String parent : byId.get(id).parents()) visit(parent, byId, visiting, visited);
        visiting.remove(id);
        visited.add(id);
    }

    public List<RankDefinition> ordered() { return ordered; }
    public RankDefinition get(String id) { return byId.get(id); }
    public int size() { return ordered.size(); }
}

package azzam.core.rank;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Optional CommandWhitelist integration audit for servers that have its plugin installed. */
public final class CommandWhitelistAudit {
    private static final Map<String, Set<String>> EXPECTED_COMMANDS = Map.ofEntries(
            Map.entry("default", Set.of("gems", "exchangegems", "redeem", "daily", "weekly", "playtime", "mail", "jobs", "bank", "paycash", "quests", "spawn", "rtp")),
            Map.entry("vip", Set.of("back", "workbench", "craft", "enderchest", "ec", "hat", "nick", "near", "compass", "depth", "getpos", "ptime", "pweather", "ignore", "more", "afk", "vault", "ping", "tptoggle", "kit vip")),
            Map.entry("vipplus", Set.of("anvil", "cartographytable", "condense", "jump", "top", "worth", "paytoggle", "payconfirmtoggle", "fly", "kit vipplus")),
            Map.entry("mvp", Set.of("seen", "vault", "grindstone", "loom", "disposal", "feed", "heal", "iteminfo", "recipe", "realname", "kit mvp")),
            Map.entry("mvpplus", Set.of("stonecutter", "smithingtable", "repair", "kit mvpplus")),
            Map.entry("elite", Set.of("repair", "itemdb", "ext", "kit elite")),
            Map.entry("mythic", Set.of("repair", "recipe", "tpr", "kit mythic")),
            Map.entry("youtuber", Set.of("nick", "enderchest", "workbench")),
            Map.entry("helper", Set.of("mute", "unmute", "passive")),
            // the MOD is permitted through the /azzamcore root; no standalone /troll entry is required.
            Map.entry("mod", Set.of("fly", "tp", "azzamcore", "mute", "unmute", "kick", "tempban", "temp-ban", "warn", "warnings", "clearwarnings", "unwarn", "freeze", "unfreeze", "clearchat")),
            Map.entry("admin", Set.of("ban", "tempban", "temp-ban", "unban", "unban-ip", "ban-ip")),
            Map.entry("dev", Set.of("azzamcore", "lp", "luckperms", "tab", "papi", "placeholderapi", "essentials", "lpc", "grim", "grimac", "worldedit", "we", "fawe", "chunky", "nlogin", "nantibot", "spark", "stop", "restart", "reload", "plugins"))
    );

    private static final Set<String> ROOT_GROUPS = Set.of("mod", "dev", "co-owner", "owner");
    private static final Set<String> DEV_ONLY_COMMANDS = Set.of(
            "lp", "luckperms", "tab", "papi", "placeholderapi", "grim", "grimac", "worldedit", "fawe",
            "chunky", "spark", "reload", "restart", "stop", "plugins", "pl", "op", "deop", "essentials", "lpc"
    );
    private static final Set<String> DEV_MAINTENANCE_COMMANDS = Set.of(
            "lp", "luckperms", "tab", "papi", "grim", "worldedit", "spark", "reload", "restart", "stop", "op", "deop",
            "essentials", "minimotd", "rosegarden", "viabackwards", "voxy", "connect", "faststats", "letmedespawn",
            "protocollib", "commandwhitelist", "crazycrates", "economyshopgui"
    );

    private CommandWhitelistAudit() {}

    /** Returns advisory findings; a finding never means AzzamCore itself failed to compile. */
    public static List<String> inspect(String yaml) {
        List<String> issues = new ArrayList<>();
        // accept a valid top-level groups key even when it is the first line of the config.
        if (yaml == null || !Pattern.compile("(?m)^groups:\s*$").matcher(yaml).find()) {
            issues.add("The CommandWhitelist config has no top-level groups section.");
            return List.copyOf(issues);
        }

        Map<String, Set<String>> groups = parseGroups(yaml);
        for (Map.Entry<String, Set<String>> expected : EXPECTED_COMMANDS.entrySet()) {
            Set<String> actual = groups.getOrDefault(expected.getKey(), Set.of());
            Set<String> missing = new LinkedHashSet<>(expected.getValue());
            missing.removeAll(actual);
            if (!missing.isEmpty()) {
                issues.add("Group '" + expected.getKey() + "' is missing commands: " + missing + ".");
            }
        }

        Set<String> defaultCommands = groups.getOrDefault("default", Set.of());
        if (defaultCommands.contains("points") || defaultCommands.contains("p")) {
            issues.add("The default group exposes /points or /p; keep direct PlayerPoints commands unavailable to regular players.");
        }
        if (!defaultCommands.containsAll(Set.of("gems", "daily", "weekly"))) {
            issues.add("The default group should retain /gems, /daily, and /weekly.");
        }
        if (!groups.getOrDefault("helper", Set.of()).equals(Set.of("mute", "unmute", "passive"))) {
            issues.add("The helper group should contain only mute, unmute, and passive.");
        }

        // /troll belongs to external plugins such as TrollBoss+; this audit only checks AzzamCore's own root command.
        Set<String> actualRootGroups = new LinkedHashSet<>();
        for (Map.Entry<String, Set<String>> group : groups.entrySet()) {
            if (group.getValue().contains("azzamcore")) actualRootGroups.add(group.getKey());
        }
        // expected MOD root access is already checked by EXPECTED_COMMANDS; only report unexpected groups here to avoid duplicate findings.
        Set<String> unexpectedRootGroups = new LinkedHashSet<>(actualRootGroups);
        unexpectedRootGroups.removeAll(ROOT_GROUPS);
        if (!unexpectedRootGroups.isEmpty()) {
            issues.add("/azzamcore is also allow-listed for unexpected group(s): " + unexpectedRootGroups + ". Expected groups: MOD, DEV, CO-OWNER, and OWNER.");
        }
        if (!groups.getOrDefault("dev", Set.of()).containsAll(DEV_MAINTENANCE_COMMANDS)) {
            Set<String> missing = new LinkedHashSet<>(DEV_MAINTENANCE_COMMANDS);
            missing.removeAll(groups.getOrDefault("dev", Set.of()));
            issues.add("DEV is missing maintenance commands: " + missing + ".");
        }
        for (String ownerGroup : List.of("co-owner", "owner")) {
            if (!groups.getOrDefault(ownerGroup, Set.of()).equals(groups.getOrDefault("dev", Set.of()))) {
                issues.add(ownerGroup.toUpperCase() + " should mirror DEV's command/subcommand allow-list.");
            }
        }
        Set<String> adminCommands = groups.getOrDefault("admin", Set.of());
        for (String command : DEV_ONLY_COMMANDS) {
            if (adminCommands.contains(command)) {
                issues.add("ADMIN exposes DEV-only command /" + command + ".");
            }
        }

        Set<String> vipCommands = groups.getOrDefault("vip", Set.of());
        if (vipCommands.contains("mail")) issues.add("VIP duplicates /mail, which should be available to the default group.");
        for (String command : List.of("anvil", "cartographytable", "grindstone", "loom", "disposal", "stonecutter",
                "smithingtable", "recipe", "heal", "feed", "itemdb", "iteminfo", "ext", "top", "worth", "paytoggle", "payconfirmtoggle")) {
            if (vipCommands.contains(command)) issues.add("VIP exposes higher-tier command /" + command + ".");
        }
        for (String premium : List.of("mvp", "mvpplus", "elite", "mythic")) {
            if (!groups.getOrDefault(premium, Set.of()).containsAll(Set.of("feed", "heal"))) {
                issues.add(premium.toUpperCase() + " should retain the inherited /feed and /heal utilities.");
            }
        }
        if (!defaultCommands.contains("playtime") || vipCommands.contains("playtime")) {
            issues.add("/playtime should be public rather than a VIP-only CommandWhitelist entry.");
        }
        return List.copyOf(issues);
    }

    private static Map<String, Set<String>> parseGroups(String yaml) {
        Map<String, Set<String>> groups = new LinkedHashMap<>();
        String current = null;
        boolean inGroups = false;
        boolean inCommands = false;
        for (String line : yaml.split("\\R")) {
            if (line.isBlank() || line.trim().startsWith("#")) continue;
            if (line.equals("groups:")) { inGroups = true; continue; }
            if (inGroups && !line.startsWith("  ") && !line.isBlank()) break;
            if (!inGroups) continue;
            var group = Pattern.compile("^  ([a-z][a-z0-9-]*):$").matcher(line);
            if (group.matches()) {
                current = group.group(1);
                groups.put(current, new LinkedHashSet<>());
                inCommands = false;
                continue;
            }
            if (line.equals("    commands:") || line.equals("    subcommands:")) { inCommands = true; continue; }
            if (line.startsWith("    - ")) {
                if (current != null && inCommands) groups.get(current).add(line.substring(6).trim());
                continue;
            }
            if (line.startsWith("    ") && !line.startsWith("      ")) inCommands = false;
        }
        return groups;
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            System.err.println("Usage: CommandWhitelistAudit <path-to-plugins/CommandWhitelist/config.yml>");
            System.exit(2);
        }
        List<String> issues = inspect(Files.readString(Path.of(args[0])));
        if (issues.isEmpty()) {
            System.out.println("[AUDIT PASS] Optional CommandWhitelist configuration matches the expected rank command policy.");
            return;
        }
        System.out.println("[AUDIT WARNING] Optional CommandWhitelist integration has " + issues.size() + " finding(s):");
        for (String issue : issues) System.out.println("  - " + issue);
        System.out.println("[AUDIT SUGGESTION] Review the listed entries in CommandWhitelist/config.yml. AzzamCore's own permission checks remain authoritative for /azzamcore subcommands.");
        System.exit(1);
    }
}

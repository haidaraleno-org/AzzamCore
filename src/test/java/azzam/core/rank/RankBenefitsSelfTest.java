package azzam.core.rank;




import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Dependency-free cross-check for AzzamCore rank benefits and EssentialsX home rules. */
public final class RankBenefitsSelfTest {
    private record RankData(int homeLimit, List<String> parents, Set<String> requiredPermissions) {}

    private RankBenefitsSelfTest() {}

    public static void main(String[] args) throws Exception {
        Path registryPath = Path.of("src/main/resources/rank-definitions.yml");
        String registry = Files.readString(registryPath);
        // use the tracked EssentialsX fixture so rank checks do not depend on external deployment folders.
        String essentials = readEmbeddedFixture("/fixtures/plugins/Essentials/config.yml");
        // commandWhitelist is optional; its live configuration is audited separately only when its plugin JAR exists.
        // validate premium EssentialsX kits and their free-claim schedule from the committed fixture.
        String essentialsKits = readEmbeddedFixture("/fixtures/plugins/Essentials/kits.yml");
        // verify PlayerPoints currency settings from the embedded fixture. Provider configuration is part of the contract; I do not treat it as sample-file wallpaper.
        String playerPointsConfig = readEmbeddedFixture("/fixtures/plugins/PlayerPoints-config.yml");
        // validate Indonesian PlayerPoints currency labels from the embedded locale fixture.
        String playerPointsLocale = readEmbeddedFixture("/fixtures/plugins/PlayerPoints-locale-id_ID.yml");
        String pluginManifest = Files.readString(Path.of("src/main/resources/plugin.yml"));
        // assert the descriptor uses Vault's Bukkit plugin name, not the VaultUnlocked download/display name.
        String vaultBridgeSource = Files.readString(Path.of("src/main/economy/VaultBridge.java"));
        if (!pluginManifest.contains("  - Vault") || pluginManifest.contains("  - VaultUnlocked")
                || !vaultBridgeSource.contains("getPlugin(\"Vault\")")
                || !vaultBridgeSource.contains("!\"2.21.1\".equals(vaultVersion)")) {
            throw new IllegalStateException("AzzamCore must resolve VaultUnlocked through the Bukkit plugin name Vault and preserve the pinned 2.21.1 check.");
        }
        // guard the PlaceholderAPI soft-dependency and the formatted cash/bank identifiers exposed to TAB. this check stays.
        String placeholderSource = Files.readString(Path.of("src/main/placeholder/AzzamPlaceholderExpansion.java"));
        if (!pluginManifest.contains("  - PlaceholderAPI")
                || !placeholderSource.contains("case \"bank_balance_formatted\"")
                || !placeholderSource.contains("case \"cash_balance_formatted\"")) {
            throw new IllegalStateException("PlaceholderAPI must be a soft dependency and expose the formatted cash/bank placeholder identifiers.");
        }
        // reject duplicate permission keys in plugin.yml; duplicate YAML declarations are ambiguous across parsers.
        if (countOccurrences(pluginManifest, "\n  azzamcore.seen:") != 1) {
            throw new IllegalStateException("plugin.yml must declare azzamcore.seen exactly once.");
        }
        String pluginSource = Files.readString(Path.of("src/main/core/AzzamCorePlugin.java"));
        // require a real expansion.register() call and startup diagnostics rather than merely declaring placeholder names. not buying it.
        if (!pluginSource.contains("if (expansion.register())")
                || !pluginSource.contains("Registered PlaceholderAPI expansion 'azzamcore'")) {
            throw new IllegalStateException("AzzamCore must register its PlaceholderAPI expansion and log the registration result.");
        }
        // argument completion now lives in a pure shared engine so it can be exhaustively tested without a Paper runtime.
        String commandCompletionSource = Files.readString(Path.of("src/main/core/CommandCompletionEngine.java"));
        // verify the player-facing PlayerPoints aliases are blocked even for wildcard/OP holders.
        String playerPointsGuard = Files.readString(Path.of("src/main/economy/PlayerPointsCommandGuard.java"));
        // verify the chest-menu exchange path and the separate whole-server rate notifications.
        String economyMenuSource = Files.readString(Path.of("src/main/economy/EconomyMenuService.java"));
        String dailyRateSource = Files.readString(Path.of("src/main/exchange/DailyRateService.java"));
        String rupiahFormatterSource = Files.readString(Path.of("src/main/util/RupiahFormatter.java"));
        String muteServiceSource = Files.readString(Path.of("src/main/rank/RankMuteService.java"));
        String voucherSource = Files.readString(Path.of("src/main/voucher/VoucherService.java"));
        String rankUpgradeSource = Files.readString(Path.of("src/main/rank/RankUpgradeService.java"));
        // build 11 audit must inspect live plugin permissions and collapse repeated requirements through actual rank inheritance.
        String pluginAuditorSource = Files.readString(Path.of("src/main/rank/LuckPermsRankAuditor.java"));
        String pluginAuditPolicySource = Files.readString(Path.of("src/main/rank/PluginPermissionAuditPolicy.java"));

        // paper BasicCommand labels now own the public names; no legacy /azzam moderation aliases remain declared in plugin.yml.
        if (pluginManifest.contains("commands:") || !pluginManifest.contains("azzamcore.moderation.bypass:")
                || !pluginManifest.contains("azzamcore.kick:") || !pluginManifest.contains("azzamcore.mute:")) {
            throw new IllegalStateException("Native Paper command registration and moderation permissions must be declared without legacy YAML commands.");
        }
        // verify the native command registry exposes plain moderation names and integrates the management tree under /azzamcore.
        for (String label : List.of("gems", "exchangegems", "redeem", "azzamcore", "mute", "unmute", "kick", "tempban", "temp-ban", "ban", "ban-ip", "unban", "unban-ip")) {
            if (!pluginSource.contains("register(\"" + label + "\"")) {
                throw new IllegalStateException("Missing native Paper command registration: " + label);
            }
        }
        if (pluginSource.contains("register(\"azzamkick\"") || pluginSource.contains("register(\"azzammute\"")
                || pluginSource.contains("register(\"azzamunmute\"")) {
            throw new IllegalStateException("Legacy /azzam-prefixed moderation commands must not be registered.");
        }
        // rank-protected handlers and the shared mute service must enforce explicit bypass and lower-rank target checks.
        if (!pluginSource.contains("!rankMuteService.canModerate(actor, target)")
                || !muteServiceSource.contains("if (hasModerationBypass(target))")
                || !muteServiceSource.contains("azzamcore.moderation.bypass")) {
            throw new IllegalStateException("Moderation handlers must enforce target-rank and bypass protections.");
        }
        // administrative /azzamcore access stays DEV/OP/console-only, with a narrowly tested MOD+ Mischief Protocol exception.
        if (!pluginSource.contains("CoreCommandAccessPolicy.canUse") || !pluginSource.contains("CoreCommandAccessPolicy.canUseInvocation")
                || !pluginSource.contains("register(\"azzamcore\"")
                || !pluginSource.contains("getInheritedGroups(user.getQueryOptions())")
                || !pluginSource.contains("onRestrictedCoreCommand(PlayerCommandPreprocessEvent event)")
                || !pluginSource.contains("onPlayerCommandSend(PlayerCommandSendEvent event)")
                || !pluginManifest.contains("azzamcore.admin:") || !pluginManifest.contains("default: op")) {
            throw new IllegalStateException("Administrative /azzamcore access must remain console/OP/DEV-only; MOD+ may pass preprocess only for the Mischief Protocol subcommand.");
        }

        // every native command delegates completion to the shared tested engine, including moderation subcommands and aliases.
        // check grouped switch labels as they are actually declared by the shared completion engine.
        for (String branch : List.of("case \"gems\"", "case \"exchangegems\"", "case \"mute\"",
                "case \"unmute\"", "case \"tempban\", \"temp-ban\"", "case \"warn\"",
                "case \"unwarn\", \"warnings\", \"clearwarnings\", \"freeze\", \"unfreeze\"",
                "case \"clearchat\"", "case \"azzamcore\"")) {
            if (!commandCompletionSource.contains(branch)) {
                throw new IllegalStateException("Shared command completion engine is missing route: " + branch);
            }
        }
        // console-only forced rank vouchers are suggested only for the console and still record the true issuer.
        if (!commandCompletionSource.contains("args.length == 6 && args[1].equalsIgnoreCase(\"issue\")")
                || !commandCompletionSource.contains("context.console()")
                || !pluginSource.contains("String issuer = isConsole(sender) ? \"CONSOLE\" : sender.getName()")) {
            throw new IllegalStateException("Console rank-voucher force completion and canonical issuer tracking are required.");
        }
        if (!commandCompletionSource.contains("List.of(\"status\", \"on\", \"off\")")) {
            throw new IllegalStateException("AzzamCore debug status/on/off completion is required.");
        }
        // rank vouchers are premium-only strict upgrades unless their issuing record proves console-forced override.
        if (!voucherSource.contains("issueRank(") || !voucherSource.contains("type\", \"rank\"")
                || !rankUpgradeSource.contains("currentWeight >= targetWeight")
                || !rankUpgradeSource.contains("forceWasConsoleIssued")) {
            throw new IllegalStateException("Rank vouchers must enforce one-way upgrades, with console-only forced overrides.");
        }

        // the rank-shop GUI must filter out same/lower ranks before showing purchase offers.
        if (!rankUpgradeSource.contains("availableOffers(Player player)")
                || !rankUpgradeSource.contains(".filter(rank -> rank.weight() > currentWeight)")
                || !economyMenuSource.contains("rankUpgradeService.availableOffers(player)")) {
            throw new IllegalStateException("Gems rank shop must display only eligible upward rank upgrades.");
        }

        Map<String, RankData> ranks = parseRanks(registry);
        // /mail is a basic communication utility for MEMBER, while combat-relevant /heal and /feed begin at MVP.
        if (!ranks.get("default").requiredPermissions().containsAll(Set.of("essentials.mail", "essentials.mail.send"))
                || ranks.get("vip").requiredPermissions().contains("essentials.mail")
                || ranks.get("vipplus").requiredPermissions().contains("essentials.feed")
                || !ranks.get("mvp").requiredPermissions().containsAll(Set.of("essentials.feed", "essentials.heal"))
                || ranks.get("mvpplus").requiredPermissions().contains("essentials.heal")
                || !essentials.contains("heal: 600") || !essentials.contains("feed: 300")
                || !essentials.contains("command-cooldown-persistence: true")) {
            throw new IllegalStateException("Build 11 must grant /mail to all players and reserve /heal + /feed for MVP+ with separate persistent cooldowns.");
        }
        // the smarter audit must include each premium command permission once at its owning rank, then recognize it through inheritance.
        for (String rank : List.of("vip", "vipplus", "mvp", "mvpplus", "elite", "mythic")) {
            if (!ranks.get(rank).requiredPermissions().containsAll(Set.of(
                    "azzamcore.passive.duration." + rank, "azzamcore.passive.cooldown." + rank))) {
                throw new IllegalStateException("The permission audit registry is missing the premium /passive tier nodes for " + rank + ".");
            }
        }
        // higher premium ranks receive longer passive windows but progressively shorter re-use cooldowns than MEMBER.
        // load passive cooldown defaults from the committed AzzamCore config fixture.
        String combatConfigForCooldowns = readEmbeddedFixture("/fixtures/plugins/AzzamCore/config.yml");
        if (!combatConfigForCooldowns.contains("cooldown-seconds: 3600")
                || !combatConfigForCooldowns.contains("vip-seconds: 3300")
                || !combatConfigForCooldowns.contains("vipplus-seconds: 3000")
                || !combatConfigForCooldowns.contains("mvp-seconds: 2700")
                || !combatConfigForCooldowns.contains("mvpplus-seconds: 2400")
                || !combatConfigForCooldowns.contains("elite-seconds: 2100")
                || !combatConfigForCooldowns.contains("mythic-seconds: 1800")) {
            throw new IllegalStateException("Premium passive re-use cooldowns must become progressively shorter than MEMBER's baseline.");
        }
        if (!ranks.get("mvp").requiredPermissions().containsAll(Set.of("essentials.heal", "essentials.feed", "azzamcore.seen"))
                || ranks.get("mvpplus").requiredPermissions().contains("essentials.heal")
                || !ranks.get("mod").requiredPermissions().contains("azzamcore.passive.permanent")
                || !ranks.get("dev").requiredPermissions().containsAll(Set.of("azzamcore.npc.manage", "azzamcore.dangerzone.manage", "azzamcore.quest.manage"))) {
            throw new IllegalStateException("The audit registry must cover /heal, /feed, /seen, permanent MOD passive, and DEV NPC/Danger Zone/quest management.");
        }
        // the MOD and inherited staff ranks must bypass only Heal, Feed and Repair cooldowns, while ordinary ranks retain persistent limits.
        if (!ranks.get("mod").requiredPermissions().containsAll(Set.of(
                    "essentials.commandcooldowns.bypass.heal", "essentials.commandcooldowns.bypass.feed",
                    "essentials.commandcooldowns.bypass.repair", "essentials.heal.cooldown.bypass",
                    "essentials.feed.cooldown.bypass", "essentials.repair"))
                || !essentials.contains("heal: 600") || !essentials.contains("feed: 300")
                || !essentials.contains("repair: 600")) {
            throw new IllegalStateException("MOD+ must have zero cooldown for /heal, /feed and /repair; public/premium cooldowns remain configured.");
        }
        Map<String, Integer> registryHomes = new LinkedHashMap<>();
        ranks.forEach((id, rank) -> registryHomes.put(id, rank.homeLimit()));
        // all premium home tiers are expanded, while MYTHIC and all higher special/staff ranks are unlimited.
        Map<String, Integer> expectedHomes = Map.ofEntries(
                Map.entry("default", 6), Map.entry("vip", 12), Map.entry("vipplus", 20),
                Map.entry("mvp", 30), Map.entry("mvpplus", 45), Map.entry("elite", 60),
                Map.entry("mythic", -1), Map.entry("youtuber", -1), Map.entry("helper", -1),
                Map.entry("muted", -1), Map.entry("mod", -1), Map.entry("admin", -1),
                Map.entry("dev", -1), Map.entry("co-owner", -1), Map.entry("owner", -1));
        if (!registryHomes.equals(expectedHomes)) {
            throw new IllegalStateException("Rank registry home limits do not match the approved schedule: " + registryHomes);
        }

        Map<String, Integer> essentialsHomes = parseEssentialsHomeLimits(essentials);
        Map<String, Integer> expectedEssentials = Map.ofEntries(
                Map.entry("default", 6), Map.entry("vip", 12), Map.entry("vipplus", 20),
                Map.entry("mvp", 30), Map.entry("mvpplus", 45), Map.entry("elite", 60));
        if (!essentialsHomes.equals(expectedEssentials)) {
            throw new IllegalStateException("EssentialsX home tiers differ from the reviewed tier schedule: " + essentialsHomes);
        }
        // model EssentialsX's real max-matching-tier behavior through the configured rank-parent graph.
        if (!ranks.get("default").requiredPermissions().contains("essentials.sethome.multiple")) {
            throw new IllegalStateException("MEMBER/default must have the base essentials.sethome.multiple permission.");
        }
        // changed in Build 12: FAWE mass-edit permission must not leak to MEMBER through the direct default-rank registry.
        Set<String> faweAdminPermissions = Set.of("worldedit.replacenear", "fawe.worldguard", "fawe.worldguard.member");
        if (ranks.get("default").requiredPermissions().stream().anyMatch(faweAdminPermissions::contains)
                || !ranks.get("admin").requiredPermissions().containsAll(faweAdminPermissions)
                || ranks.get("admin").requiredPermissions().stream().anyMatch(Set.of(
                        "fawe.admin", "fawe.bypass", "fawe.bypass.regions", "worldguard.region.bypass")::contains)) {
            throw new IllegalStateException("Build 13 must reserve replacenear and WorldGuard FAWE region permissions for ADMIN without granting a global bypass.");
        }
        // check premium Jobs, AuctionHouse, and QuickShop permission nodes instead of trusting benefit text. lore can promise anything; inherited nodes decide what a player actually receives.
        Map<String, String> jobTiers = Map.of("vip", "jobs.max.2", "vipplus", "jobs.max.3", "mvp", "jobs.max.4",
                "mvpplus", "jobs.max.5", "elite", "jobs.max.6", "mythic", "jobs.max.8");
        Map<String, String> shopTiers = Map.of("vip", "azzam.shoplimit.vip", "vipplus", "azzam.shoplimit.vipplus",
                "mvp", "azzam.shoplimit.mvp", "mvpplus", "azzam.shoplimit.mvpplus", "elite", "azzam.shoplimit.elite", "mythic", "azzam.shoplimit.mythic");
        for (String id : jobTiers.keySet()) {
            if (!ranks.get(id).requiredPermissions().contains(jobTiers.get(id))
                    || !ranks.get(id).requiredPermissions().contains(shopTiers.get(id))
                    || !ranks.get(id).requiredPermissions().contains("auctionhouse.rank." + id)) {
                throw new IllegalStateException("Premium rank " + id + " is missing its expanded Jobs/AuctionHouse/QuickShop benefits.");
            }
        }
        // ensure DEV is a parallel MOD branch, never an ADMIN child or parent.
        if (!ranks.get("dev").parents().equals(List.of("mod"))
                || !ranks.get("admin").parents().equals(List.of("mod"))
                || !ranks.get("co-owner").parents().contains("dev")
                || !ranks.get("owner").parents().contains("co-owner")
                || !ranks.get("co-owner").requiredPermissions().contains("commandwhitelist.group.co-owner")
                || !ranks.get("owner").requiredPermissions().contains("commandwhitelist.group.owner")) {
            throw new IllegalStateException("DEV must inherit MOD; ownership must inherit DEV so Co-Owner/Owner receive maintenance access.");
        }
        // no public rank receives PlayerPoints command access; the custom /gems API replaces /points entirely.
        if (ranks.get("default").requiredPermissions().contains("playerpoints.me")
                || registry.contains("/points") || !registry.contains("/gems")) {
            throw new IllegalStateException("MEMBER/default must use /gems and must not depend on PlayerPoints commands.");
        }
        if (!playerPointsGuard.contains("event.setCancelled(true)")
                || !playerPointsGuard.contains("\"points\"") || !playerPointsGuard.contains("\"p\"")
                || !playerPointsGuard.contains("/gems instead; Gems cannot be transferred")
                || !playerPointsGuard.contains("subcommand.equals(\"pay\")")
                || !playerPointsGuard.contains("command.setExecutor")
                || !pluginSource.contains("pointsCommandGuard.disablePluginCommands()")) {
            throw new IllegalStateException("All public PlayerPoints aliases and server-side pay commands must be blocked.");
        }
        // require both chest menus to use the shared exchange transaction service and explain that balances are personal.
        if (!economyMenuSource.contains("createMenu(MenuType.OVERVIEW")
                || !economyMenuSource.contains("createMenu(MenuType.EXCHANGE")
                || !economyMenuSource.contains("exchanges.exchange(player, holder.amount)")
                || !economyMenuSource.contains("Gems cannot be transferred")) {
            throw new IllegalStateException("Both Gems chest GUIs must be wired to the journaled exchange service.");
        }
        // verify startup/day/manual rate updates use distinct server broadcasts and the Indonesian Rupiah formatter. this check stays.
        String pluginConfig = Files.readString(Path.of("src/main/resources/config.yml"));
        if (!dailyRateSource.contains("announceChange(day, previousRate, selectedRate, source)")
                || !dailyRateSource.contains("announceChange(day, previousRate, rate, \"console-manual\")")
                || !pluginSource.contains("messages.rate-manual-broadcast")
                || !pluginSource.contains("messages.rate-daily-broadcast")
                || !pluginSource.contains("pendingRateAnnouncements")
                || !pluginSource.contains("onPlayerJoin(PlayerJoinEvent event)")
                || !pluginConfig.contains("rate-manual-broadcast:") || !pluginConfig.contains("rate-daily-broadcast:")
                || !rupiahFormatterSource.contains("return \"Rp \" + formatter.format(amount)")) {
            throw new IllegalStateException("Manual/daily rate broadcasts and Indonesian Rupiah formatting must be configured.");
        }
        // assert zero new-account cash and inspect only the one-time starter kit for hidden money commands. not buying it.
        String starterKit = kitSection(essentialsKits, "starter");
        if (!essentials.contains("starting-balance: 0") || starterKit.isBlank()
                || starterKit.toLowerCase(java.util.Locale.ROOT).contains("/eco give")) {
            throw new IllegalStateException("New players must start at Rp 0 and the starter kit must not grant cash.");
        }
        if (registry.contains("- playerpoints.*") || !playerPointsConfig.contains("vault: false")
                || !playerPointsConfig.contains("locale: id_ID")
                || !playerPointsLocale.contains("currency-singular: Gem")
                || !playerPointsLocale.contains("currency-plural: Gems")) {
            throw new IllegalStateException("PlayerPoints must remain an internal, separate Gems balance store; the id_ID locale must say Gem/Gems and members must not receive playerpoints.*.");
        }
        for (Map.Entry<String, Integer> tier : essentialsHomes.entrySet()) {
            // essentialsX finite tiers are the six capped groups; MYTHIC and above use the explicit unlimited node.
            if (!tier.getKey().equals("default")
                    && !ranks.get(tier.getKey()).requiredPermissions().contains("essentials.sethome.multiple." + tier.getKey())) {
                throw new IllegalStateException("Rank " + tier.getKey() + " is missing its direct EssentialsX home-tier permission.");
            }
            if (ranks.get(tier.getKey()).homeLimit() != tier.getValue()) {
                throw new IllegalStateException("Home tier " + tier.getKey() + " does not match its registry value.");
            }
        }
        for (String id : ranks.keySet()) {
            if (Set.of("muted", "mythic", "youtuber", "helper", "mod", "admin", "dev", "co-owner", "owner").contains(id)) continue;
            Set<String> lineage = lineage(id, ranks, new LinkedHashSet<>());
            if (!lineage.contains("default")) {
                throw new IllegalStateException("Rank " + id + " does not inherit MEMBER/default's multiple-home permission.");
            }
            int effective = essentialsHomes.get("default");
            for (Map.Entry<String, Integer> tier : essentialsHomes.entrySet()) {
                if (lineage.contains(tier.getKey())) effective = Math.max(effective, tier.getValue());
            }
            if (effective != ranks.get(id).homeLimit()) {
                throw new IllegalStateException("Effective EssentialsX home count for " + id + " is " + effective
                        + ", but registry expects " + ranks.get(id).homeLimit());
            }
        }
        // the MYTHIC, independent YOUTUBER/HELPER groups, and MOD own the unlimited-home grant; staff descendants inherit it once.
        for (String id : List.of("mythic", "youtuber", "helper", "mod", "admin", "dev", "co-owner", "owner")) {
            if (ranks.get(id).homeLimit() != -1) {
                throw new IllegalStateException(id + " must have unlimited homes (-1).");
            }
            boolean grantOwnedHere = Set.of("mythic", "youtuber", "helper", "mod").contains(id);
            boolean hasDirectUnlimitedNode = ranks.get(id).requiredPermissions().contains("essentials.sethome.multiple.unlimited");
            if (grantOwnedHere != hasDirectUnlimitedNode) {
                throw new IllegalStateException(id + " must " + (grantOwnedHere ? "own" : "inherit")
                        + " essentials.sethome.multiple.unlimited instead of duplicating it at every descendant rank.");
            }
        }
        for (String id : List.of("admin", "dev", "co-owner", "owner")) {
            if (!lineage(id, ranks, new LinkedHashSet<>()).contains("mod")) {
                throw new IllegalStateException(id + " must inherit the MOD unlimited-home permission.");
            }
        }

        // only EssentialsX rank-kit grants remain in this core rank test; CommandWhitelist is audited separately as an optional integration.
        for (String premiumRank : List.of("vip", "vipplus", "mvp", "mvpplus", "elite", "mythic")) {
            if (!ranks.get(premiumRank).requiredPermissions().contains("essentials.kits." + premiumRank)) {
                throw new IllegalStateException("Premium rank " + premiumRank + " is missing its own EssentialsX kit permission.");
            }
        }

        // helpers must not be granted EssentialsX mute toggles; AzzamCore owns the timed MUTED parent.
        if (ranks.get("helper").requiredPermissions().contains("essentials.mute")
                || ranks.get("helper").requiredPermissions().contains("essentials.unmute")
                || !ranks.get("helper").requiredPermissions().contains("azzamcore.mute")
                || !ranks.get("helper").requiredPermissions().contains("azzamcore.unmute")) {
            throw new IllegalStateException("HELPER must use the AzzamCore LuckPerms-backed mute/unmute permissions.");
        }
        // build 11 warning/freeze/chat tools begin at MOD; HELPER remains strictly mute/unmute-only.
        for (String node : List.of("azzamcore.warn", "azzamcore.warnings", "azzamcore.clearwarnings",
                "azzamcore.unwarn", "azzamcore.freeze", "azzamcore.clearchat", "azzamcore.kick", "azzamcore.tempban")) {
            if (ranks.get("helper").requiredPermissions().contains(node)) {
                throw new IllegalStateException("HELPER must not have MOD+ moderation permission: " + node);
            }
        }
        if (!ranks.get("mod").requiredPermissions().containsAll(List.of("azzamcore.warn", "azzamcore.warnings",
                "azzamcore.clearwarnings", "azzamcore.unwarn", "azzamcore.freeze", "azzamcore.clearchat"))) {
            throw new IllegalStateException("MOD is missing one of the new Build 11 moderation permissions.");
        }
        // helper may mute/unmute for at most one hour but cannot kick; Mod inherits the Helper permissions and adds kick/tempban.
        if (ranks.get("helper").requiredPermissions().contains("essentials.kick")
                || ranks.get("helper").requiredPermissions().contains("essentials.kick.notify")
                || ranks.get("helper").requiredPermissions().contains("azzamcore.kick")
                || !ranks.get("helper").requiredPermissions().contains("azzamcore.mute")
                || !ranks.get("helper").requiredPermissions().contains("azzamcore.unmute")
                || !ranks.get("mod").requiredPermissions().contains("azzamcore.kick")
                || !ranks.get("mod").requiredPermissions().contains("azzamcore.tempban")) {
            throw new IllegalStateException("HELPER must have mute/unmute only; MOD must add kick and tempban.");
        }
        // essentialsX uses a valid indentless YAML sequence for disabled-commands; match the generated configuration format.
        for (String command : List.of("mute", "unmute", "kick", "ban", "tempban", "temp-ban", "ban-ip", "banip", "tempbanip", "unban", "unban-ip", "unbanip")) {
            if (!essentials.contains("- " + command + "\n")) {
                throw new IllegalStateException("EssentialsX command must be disabled to prevent conflict: " + command);
            }
        }
        // owner and Co-Owner's explicit LPC denial must coexist with the moderation bypass wildcard inheritance.
        if (!registry.contains("azzamcore.moderation.bypass") || countOccurrences(registry, "- lpc.muted") < 2) {
            throw new IllegalStateException("Owner and Co-Owner must require bypass and deny lpc.muted directly.");
        }
        // tAB's first sorting criterion puts all direct MUTED members below unmuted players, independent of their base rank.
        // validate TAB ordering against its tracked source fixture.
        String tab = readEmbeddedFixture("/fixtures/plugins/TAB/config.yml");
        if (!tab.contains("PLACEHOLDER:%luckperms_in_group_muted%:no,yes")
                || !tab.contains("GROUPS:owner,co-owner,dev,admin,mod,helper,youtuber,mythic,elite,mvpplus,mvp,vipplus,vip,default,muted")
                || !tab.contains("primary-group-finding-list:\n# Changed: resolve a direct MUTED overlay")
                || !tab.contains("- muted\n- owner\n- co-owner\n- dev")) {
            throw new IllegalStateException("MUTED must be recognized for display and sorted after all unmuted players.");
        }
        // check PlaceholderAPI's boolean token against the embedded test response. I want the parser's exact input, not a lucky guess.
        String papi = readEmbeddedFixture("/fixtures/plugins/PlaceholderAPI-config.yml");
        if (!papi.contains("'true': 'yes'") || !papi.contains("'false': 'no'")) {
            throw new IllegalStateException("PlaceholderAPI boolean output must match TAB's no,yes muted sorting order.");
        }
        // verify LPC binds its muted-chat permission in the loaded test plugin graph. without that node, mute is just a label with a stern font.
        String lpc = readEmbeddedFixture("/fixtures/plugins/LPC/config.yml");
        if (!lpc.contains("permission-node: \"lpc.muted\"") || !lpc.contains("message: \"\"")) {
            throw new IllegalStateException("LPC must enforce lpc.muted without sending a duplicate static message.");
        }
        // nicknames must drive chat, tablist, and scoreboard name fields, without Essentials' tilde marker.
        // validate TAB nickname fields against the committed group fixture.
        String tabGroups = readEmbeddedFixture("/fixtures/plugins/TAB/groups.yml");
        if (!essentials.contains("change-displayname: true") || !essentials.contains("change-playerlist: true")
                || !essentials.contains("nickname-prefix: ''")
                || !tabGroups.contains("customtabname: \"%essentials_nickname%\"")
                || !tab.contains("Name: &f%essentials_nickname%")
                || !lpc.contains("{displayname}")) {
            throw new IllegalStateException("Essentials nicknames must update chat, TAB player names, and the scoreboard without a prefix marker.");
        }
        // the installed Essentials PlaceholderAPI expansion is needed for TAB and scoreboard nickname placeholders.
        // assert the Build 11 inheritance-aware audit, one-line copy-ready group output, and direct-only CommandWhitelist toggles.
        String rankAuditSummarySource = Files.readString(Path.of("src/main/rank/RankPermissionAuditSummary.java"));
        if (!pluginAuditorSource.contains("RankPermissionAuditSummary.evaluate(")
                || !pluginAuditorSource.contains("collectAncestorRequiredPermissions")
                || !pluginAuditorSource.contains("RankPermissionAuditSummary.formatInheritance(")
                || !rankAuditSummarySource.contains("[INHERITANCE]")
                || !rankAuditSummarySource.contains("copy-ready, comma-separated")
                || !rankAuditSummarySource.contains("directOnlyPermissions")
                || !rankAuditSummarySource.contains("ancestorRequiredPermissions")
                || !rankAuditSummarySource.contains("redundantDirectGrants")
                || !rankAuditSummarySource.contains("Remove duplicate direct grants:")) {
            throw new IllegalStateException("Build 11 audit must group unique missing permissions per rank and summarize inherited requirements.");
        }
        if (!pluginAuditPolicySource.contains("SENSITIVE_EXACT")
                || !pluginAuditPolicySource.contains("SENSITIVE_PREFIXES")
                || !pluginAuditorSource.contains("Bukkit.getPluginManager().getPlugins()")
                || !pluginAuditorSource.contains("Bukkit.getPluginManager().getPermissions()")
                || !pluginAuditorSource.contains("plugin.getDescription().getPermissions()")
                || !pluginAuditorSource.contains("permission.getChildren().keySet()")
                || !pluginAuditorSource.contains("collectPermissionGrants(dev, new HashSet<>())")
                || !pluginAuditorSource.contains("PluginPermissionAuditPolicy.winningGrant(devGrants, node)")
                || !pluginAuditorSource.contains("String.join(\", \", missingDevNodes)")
                || !pluginAuditorSource.contains("verifyWildcardConfiguration(issues, details)")
                || !pluginAuditorSource.contains("collectPermissionGrants(admin, new HashSet<>())")
                || !pluginAuditorSource.contains("PluginPermissionAuditPolicy.winningGrant(adminGrants, node)")
                || pluginAuditorSource.contains("adminPermissions.checkPermission(node)")
                || !pluginAuditorSource.contains("explicit hierarchy denial is ineffective")
                || !pluginAuditPolicySource.contains("grim.alerts")
                || !pluginAuditPolicySource.contains("worldedit.")) {
            throw new IllegalStateException("The read-only audit must enumerate registered permissions, resolve direct/inherited DEV and ADMIN grant patterns, aggregate missing DEV grants, and preserve ordinary Grim/WorldEdit access.");
        }
        // require startup audit scheduling and the shipped LuckPerms wildcard order to match the DEV '*' design.
        // read LuckPerms ordering and AzzamCore startup-audit defaults from project-owned fixtures.
        String luckPermsConfig = readEmbeddedFixture("/fixtures/build-audit/plugins/LuckPerms/config.yml");
        String coreRuntimeConfig = readEmbeddedFixture("/fixtures/plugins/AzzamCore/config.yml");
        if (!pluginSource.contains("scheduleStartupRankAudit();")
                || !pluginSource.contains("handleRank(Bukkit.getConsoleSender(), new String[]{\"audit\"})")
                || !coreRuntimeConfig.contains("run-on-startup: true")
                || !coreRuntimeConfig.contains("startup-delay-ticks: 60")
                || !luckPermsConfig.contains("apply-wildcards: true")
                || !luckPermsConfig.contains("apply-default-negated-permissions-before-wildcards: false")) {
            throw new IllegalStateException("The read-only audit must run automatically after startup and LuckPerms must allow DEV's wildcard to override default-denied metadata.");
        }
        if (!registry.contains("  dev:\n    home-limit: -1\n    display-name: DEV")
                || !registry.contains("    - '*'\n    - azzamcore.rank.audit")
                || !ranks.get("dev").requiredPermissions().contains("azzamcore.shoprate.manage")
                || !registry.contains("    - lpc.muted\n    - azzamcore.moderation.bypass")) {
            throw new IllegalStateException("DEV must have wildcard audit access while explicitly denying muted/bypass protections.");
        }
        if (ranks.get("admin").requiredPermissions().stream().anyMatch(node -> Set.of(
                "azzamcore.rank.audit", "azzamcore.debug", "azzamcore.rate.manage", "azzamcore.shoprate.manage", "azzamcore.voucher.manage", "azzamcore.transaction.manage").contains(node))) {
            throw new IllegalStateException("ADMIN must not directly hold DEV-only audit/debug/economy management permissions.");
        }
        String coreConfig = Files.readString(Path.of("src/main/resources/config.yml"));
        String muteListener = Files.readString(Path.of("src/main/rank/MutedChatListener.java"));
        if (!coreConfig.contains("You are currently muted.") || !coreConfig.contains("%time_remaining%")
                || !muteListener.contains("mutes.remainingTime(player)")) {
            throw new IllegalStateException("Muted chat must display a live time-remaining message.");
        }
        // every premium tier now gets a distinct three-day reward with a modest Rupiah grant and named enchanted gear.
        Map<String, String> kitGear = Map.of("vip", "iron_helmet", "vipplus", "iron_helmet", "mvp", "diamond_helmet",
                "mvpplus", "diamond_helmet", "elite", "diamond_helmet", "mythic", "diamond_helmet");
        for (String rank : List.of("vip", "vipplus", "mvp", "mvpplus", "elite", "mythic")) {
            String section = kitSection(essentialsKits, rank).toLowerCase(java.util.Locale.ROOT);
            if (section.isBlank() || !section.contains("delay: 259200")) {
                throw new IllegalStateException("Premium kit " + rank + " must exist with a maximum three-day cooldown.");
            }
            if (!section.contains("/azzamcore kitpayout {player} " + rank) || !section.contains("protection:")
                    || !section.contains("name:&")) {
                throw new IllegalStateException("Premium kit " + rank + " must provide cash and custom-named enchanted armor.");
            }
            if (section.contains("netherite") || section.contains("totem_of_undying")
                    || section.contains("spawner") || section.contains("crate_key") || section.contains("enchanted_golden_apple")) {
                throw new IllegalStateException("Premium kit " + rank + " contains an excluded high-impact reward.");
            }
            if (!section.contains(kitGear.get(rank))) {
                throw new IllegalStateException("Premium kit " + rank + " is missing its tier gear.");
            }
        }
        // direct EssentialsX /eco is disabled; manual grants and kit payouts must go through the capped, discounted Vault router.
        String pluginRuntimeSource = Files.readString(Path.of("src/main/core/AzzamCorePlugin.java"));
        if (!essentials.contains("\n- eco\n") || !pluginRuntimeSource.contains("onConsoleEcoGive(ServerCommandEvent event)")
                || !pluginRuntimeSource.contains("onPlayerEcoGive(PlayerCommandPreprocessEvent event)")
                || !pluginRuntimeSource.contains("case \"kitpayout\"")
                || !pluginRuntimeSource.contains("case \"eco-give\"")
                || !pluginRuntimeSource.contains("parseEcoCommand(event.getMessage())")
                || !pluginRuntimeSource.contains("parseEcoCommand(event.getCommand())")
                || !pluginRuntimeSource.contains("handleKitPayout(sender, Arrays.copyOfRange(args, 1, args.length))")
                || !pluginRuntimeSource.contains("handleControlledEcoGive(sender, Arrays.copyOfRange(args, 1, args.length))")
                || !pluginRuntimeSource.contains("economy.deposit(target, gross)")) {
            throw new IllegalStateException("All direct EssentialsX eco setters and premium kit payouts must use the AzzamCore routed income path.");
        }
        // all premium-kit cash amounts are configured centrally and paid through VaultCashRouter, never EssentialsX's internal eco setter.
        Map<String, Integer> kitPayouts = Map.of("vip", 1200, "vipplus", 1500, "mvp", 1800,
                "mvpplus", 2100, "elite", 2400, "mythic", 3000);
        String payoutConfig = Files.readString(Path.of("src/main/resources/config.yml"));
        for (Map.Entry<String, Integer> payoutEntry : kitPayouts.entrySet()) {
            String kitText = kitSection(essentialsKits, payoutEntry.getKey()).toLowerCase(java.util.Locale.ROOT);
            Matcher payout = Pattern.compile("(?m)^    " + Pattern.quote(payoutEntry.getKey()) + ":\\s*(\\d+)\\s*$").matcher(payoutConfig);
            if (!kitText.contains("/azzamcore kitpayout {player} " + payoutEntry.getKey())
                    || !payout.find() || Integer.parseInt(payout.group(1)) != payoutEntry.getValue()
                    || Math.floor(payoutEntry.getValue() * 0.85) < 1_000) {
                throw new IllegalStateException("Kit " + payoutEntry.getKey() + " must use its configured routed cash payout.");
            }
            if (kitText.contains("delay: 604800") || !kitText.contains("delay: 259200")) {
                throw new IllegalStateException("Kit " + payoutEntry.getKey() + " must not retain the previous weekly cooldown.");
            }
            if (essentials.contains("  kit-" + payoutEntry.getKey() + ":")) {
                throw new IllegalStateException("EssentialsX kit " + payoutEntry.getKey() + " must no longer charge a claim fee.");
            }
        }
        // verify Build 11's 2% base reduction and 93-95% UTC buy rate while keeping sell adjustment independent. I want the test to catch crossed pricing lanes before a server owner does.
        String rateConfig = Files.readString(Path.of("src/main/resources/config.yml"));
        String rateMath = Files.readString(Path.of("src/main/shop/BuyPriceRateMath.java"));
        String rateService = Files.readString(Path.of("src/main/shop/BuyPriceRateService.java"));
        String shopFileService = Files.readString(Path.of("src/main/shop/ShopBuyPriceFileService.java"));
        String shopPriceTransformer = Files.readString(Path.of("src/main/shop/ShopBuyPriceFileTransformer.java"));
        if (!rateConfig.contains("initial-percent: 93.0") || !rateConfig.contains("daily-min-percent: 93.0")
                || !rateConfig.contains("daily-max-percent: 95.0")
                || !rateConfig.contains("initial-sell-adjustment-percent: 130.0")
                || !rateConfig.contains("daily-sell-min-adjustment-percent: 128.0")
                || !rateConfig.contains("daily-sell-max-adjustment-percent: 132.0")
                || !rateConfig.contains("manual-min-percent: 90.0")
                || !rateConfig.contains("manual-max-percent: 110.0")
                || !rateMath.contains("basePrice.multiply(valueInPercent).divide(ONE_HUNDRED")
                || !rateService.contains("initial-default") || !rateService.contains("rollIfUtcDayChanged")
                // changed: match the service's explicit UTC rollover variable; this asserts the same persisted initial-rate contract.
                || !rateService.contains("save(utcRolloverDate, initialBuy, initialSell, \"initial-default\")")
                || !rateService.contains("randomPercent(\"daily-min-percent\", \"daily-max-percent\", \"93.0\", \"95.0\")")
                || !rateService.contains("randomPercent(\"daily-sell-min-adjustment-percent\", \"daily-sell-max-adjustment-percent\", \"128.0\", \"132.0\")")
                || !rateService.contains("consoleOverride ? BuyPriceRateMath.parseNonNegativePercent(input)")
                || !pluginSource.contains("shopBuyRates.setChangeListener(this::announceShopRateChange)")
                || !pluginSource.contains("shopBuyRates.rollIfUtcDayChanged()")
                || !shopFileService.contains("ShopBuyPriceFileTransformer.apply")
                || !shopFileService.contains("resolve(\"shops\")")
                || !shopFileService.contains("reloadEconomyShopGui")
                || !shopPriceTransformer.contains("previousAppliedPrice")) {
            throw new IllegalStateException("Shop buy-rate must rewrite visible YAML prices from saved base values, honor the configured initial and daily buy/sell ranges, and reset on UTC days.");
        }
        // the Build 11 Gems exchange screen places the only confirmation tile directly below the emerald quantity item.
        if (!economyMenuSource.contains("MENU_SIZE = 45") || !economyMenuSource.contains("QUANTITY_SLOT = 22")
                || !economyMenuSource.contains("EXCHANGE_CONFIRM_SLOT = 31") || !economyMenuSource.contains("Material.BLACK_STAINED_GLASS_PANE")
                || !economyMenuSource.contains("Estimated total:") || !economyMenuSource.contains("OVERVIEW_RANK_SLOT = 31")
                || !economyMenuSource.contains("openRankShop(player)") || !pluginSource.contains("register(\"rankshop\"")) {
            throw new IllegalStateException("Gems shop must include the rank-shop entry, dedicated preview, and confirmation below the emerald.");
        }
        // /azzamcore shop-rate must display the two real percentage divisions and the combined sell multiplier. this check stays.
        if (!pluginSource.contains("Buy prices: ") || !pluginSource.contains("Sell prices: ")
                || pluginSource.contains("Effective sell price:") || pluginSource.contains("× 100")) {
            throw new IllegalStateException("Shop-rate status must show clean percentage values without the old calculation/formula block.");
        }
        String prefixConfig = Files.readString(Path.of("src/main/resources/config.yml"));
        // all dedicated identities now use white brackets; no generic [SERVER] identity remains.
        if (prefixConfig.contains("prefix: \"<gray>[<white>SERVER<gray>] <reset>\"")
                || !prefixConfig.contains("core-prefix: \"<white>[<white>AzzamCore<white>] <reset>\"")
                || !prefixConfig.contains("security: \"<white>[<white>AzzamSecurity<white>] <reset>\"")
                || !prefixConfig.contains("info: \"<white>[<white>AzzamInfo<white>] <reset>\"")
                || !prefixConfig.contains("economy: \"<white>[<white>AzzamEconomy<white>] <reset>\"")
                || !prefixConfig.contains("shop: \"<white>[<white>AzzamShop<white>] <reset>\"")
                || !prefixConfig.contains("rewards: \"<white>[<white>AzzamRewards<white>] <reset>\"")
                || !prefixConfig.contains("voucher: \"<white>[<white>AzzamVoucher<white>] <reset>\"")
                || !prefixConfig.contains("ranks: \"<white>[<white>AzzamRanks<white>] <reset>\"")
                || pluginSource.contains("[AZZAM]")) {
            throw new IllegalStateException("Build 11 must remove the generic SERVER prefix and use dedicated white-bracketed action identities.");
        }
        // /playtime is public for all players; VIP replaces that old perk with personal time/weather utilities. not buying it.
        String rewardSourceBuild10 = Files.readString(Path.of("src/main/reward/ClaimRewardService.java"));
        if (!pluginSource.contains("register(\"playtime\", \"View your accumulated survival playtime.\", null)")
                || !pluginSource.contains("register(\"seen\"") || pluginManifest.contains("azzamcore.playtime:")
                || !ranks.get("vip").requiredPermissions().contains("essentials.ptime")
                || !ranks.get("vip").requiredPermissions().contains("essentials.pweather")
                || !ranks.get("mvp").requiredPermissions().contains("azzamcore.seen")
                || !rewardSourceBuild10.contains("rewardRank(player)")
                // reward cash is a modest progression bonus rather than a major Rupiah income source.
                || !pluginConfig.contains("rank-bonuses:") || !pluginConfig.contains("daily-money: 40")
                || !pluginConfig.contains("weekly-money: 200") || !pluginConfig.contains("daily-money: 65")
                || !pluginConfig.contains("weekly-money: 325")) {
            throw new IllegalStateException("Public playtime, replacement VIP utilities, and the reduced reward schedule are incomplete.");
        }
        // all normal Vault income paths receive the economy-wide nerf before cash-cap/bank routing.
        String vaultRouterSource = Files.readString(Path.of("src/main/bank/VaultCashRouter.java"));
        String cashMathSource = Files.readString(Path.of("src/main/bank/CashBankMath.java"));
        if (!pluginConfig.contains("server-income-multiplier: 0.85")
                || !vaultRouterSource.contains("CashBankMath.applyIncomeMultiplier(amount, incomeMultiplier)")
                || !cashMathSource.contains("applyIncomeMultiplier")
                || !vaultRouterSource.contains("PLAYER_TRANSFER.get() || NON_INCOME_DEPOSIT.get()")) {
            throw new IllegalStateException("The global money-income reduction and non-income transfer exemptions must be wired into Vault.");
        }
        // assert daily/weekly, NPC quest, voucher Rupiah and premium-kit cash rewards all enter through the shared Vault route.
        if (!rewardSourceBuild10.contains("economy.deposit(player, money)")
                || !Files.readString(Path.of("src/main/quest/QuestService.java")).contains("economy.deposit(player, money)")
                || !Files.readString(Path.of("src/main/voucher/VoucherService.java")).contains("economy.deposit(player, amount)")
                || !pluginSource.contains("economy.deposit(target, gross)")
                || !pluginSource.contains("economy.deposit(target, amount)")) {
            throw new IllegalStateException("Recurring rewards, quest payouts, Rupiah vouchers, kits and manual grants must share the reduced Vault income route.");
        }
        // validate the persisted questline, mini-trial, repeatable and no-duplicate-reward transaction paths.
        String questSource = Files.readString(Path.of("src/main/quest/QuestService.java"));
        if (countOccurrences(questSource, "new Quest(\"town_") != 3
                || countOccurrences(questSource, "new Quest(\"mining_") != 3
                || countOccurrences(questSource, "new Quest(\"guardian_") != 3
                || countOccurrences(questSource, "new Quest(\"mini_") != 3
                || countOccurrences(questSource, "new Quest(\"daily_") != 9
                || !questSource.contains("placeNpc(Player staff, String lineId)")
                || !questSource.contains("normalizeLine") || !questSource.contains("lineStage(data, base, quest.line())")
                || !questSource.contains(".claim-pending") || !questSource.contains("grantQuestReward(player, quest.rupiah(), quest.gems())")
                || !questSource.contains("points.take(player.getUniqueId(), gems)")
                || !questSource.contains("repeat.") || !questSource.contains("Grand Reward: Free VIP")) {
            throw new IllegalStateException("Quest reward delivery must be recoverable, persistent and guarded against repeat claims.");
        }
        // verify VIP+ remains spawn-limited while MOD+ bypasses the region and can independently adjust fly speed.
        String travelSource = Files.readString(Path.of("src/main/travel/TravelService.java"));
        String flySpeedSource = Files.readString(Path.of("src/main/travel/FlySpeedMath.java"));
        if (!travelSource.contains("flightPlayers.containsKey(player.getUniqueId())")
                || !travelSource.contains("location.getWorld().getName().equalsIgnoreCase(spawnWorld)")
                || !travelSource.contains("onQuit(PlayerQuitEvent event)")
                || !travelSource.contains("player.hasPermission(\"azzamcore.fly.unrestricted\")")
                || !travelSource.contains("FlySpeedMath.toBukkitSpeed(level)")
                || !flySpeedSource.contains("public static final int MAX_LEVEL = 10")) {
            throw new IllegalStateException("VIP+ must remain spawn-limited while MOD+ flight is unrestricted and speed-adjustable.");
        }

        // the VIP+ keep spawn-only flight; MOD explicitly inherits unrestricted flight and the speed-setting permission.
        if (!pluginManifest.contains("azzamcore.fly:") || !pluginManifest.contains("azzamcore.fly.unrestricted:")
                || !pluginManifest.contains("azzamcore.fly.speed:") || !pluginManifest.contains("azzamcore.quest.manage:")
                || !ranks.get("vipplus").requiredPermissions().contains("azzamcore.fly")
                || !ranks.get("mod").requiredPermissions().containsAll(List.of("azzamcore.fly", "azzamcore.fly.unrestricted", "azzamcore.fly.speed"))) {
            throw new IllegalStateException("VIP+ and MOD+ flight permissions, or DEV quest-NPC management, are incomplete.");
        }
        if (!pluginManifest.contains("azzamcore.admin:") || !pluginSource.contains("CoreCommandAccessPolicy.canUse")) {
            throw new IllegalStateException("The /azzamcore administrative subcommands must remain restricted to console, OPs, and explicitly authorized DEV players.");
        }

        // daily and weekly rewards must have independent UTC claim ledgers and never charge an entry fee.
        String rewardSource = Files.readString(Path.of("src/main/reward/ClaimRewardService.java"));
        if (!rewardSource.contains("LocalDate.now(ZoneOffset.UTC)") || !rewardSource.contains("WeekFields.ISO")
                || !pluginSource.contains("register(\"daily\"") || !pluginSource.contains("register(\"weekly\"")) {
            throw new IllegalStateException("Daily and weekly rewards must use separate UTC periods and registered commands.");
        }

        // /tp and harmless prank access are deliberate MOD+ grants, not premium-rank leaks.
        if (!ranks.get("mod").requiredPermissions().containsAll(List.of("essentials.tp", "azzamcore.troll"))) {
            throw new IllegalStateException("MOD must explicitly receive Essentials /tp and the Mischief Protocol permission for /azzamcore troll.");
        }
        for (String lowerRank : List.of("default", "vip", "vipplus", "mvp", "mvpplus", "elite", "mythic", "youtuber", "helper", "muted")) {
            if (ranks.get(lowerRank).requiredPermissions().contains("essentials.tp")
                    || ranks.get(lowerRank).requiredPermissions().contains("azzamcore.troll")) {
                throw new IllegalStateException("Staff /tp or Mischief Protocol permission leaked below MOD: " + lowerRank);
            }
        }
        List<String> forbiddenNodes = List.of("essentials.fly", "essentials.god", "essentials.give", "essentials.item",
                "essentials.keepinv", "essentials.spawner.*", "essentials.invsee.modify");
        for (String forbidden : forbiddenNodes) {
            // compare complete YAML permission entries so essentials.item does not falsely match essentials.itemdb/iteminfo.
            if (registry.lines().map(String::trim).anyMatch(line -> line.equals("- " + forbidden))) {
                throw new IllegalStateException("Forbidden premium/staff permission found in rank registry: " + forbidden);
            }
        }
        // assert the 80-to-750 Gems progression and keep staff/special ranks non-purchasable.
        Set<String> exactRankLines = registry.lines().map(String::trim).collect(java.util.stream.Collectors.toSet());
        if (countOccurrences(registry, "purchase-enabled: true") != 6
                || countOccurrences(registry, "purchase-enabled: false") != 9
                || !exactRankLines.contains("price-gems: 80") || !exactRankLines.contains("price-gems: 750")
                || !exactRankLines.contains("price-gems: 140") || !exactRankLines.contains("price-gems: 225")
                || !exactRankLines.contains("price-gems: 350") || !exactRankLines.contains("price-gems: 525")) {
            throw new IllegalStateException("The six configured premium ranks must have active Gems prices; special/staff ranks must remain non-purchasable.");
        }

        // the Build 11 Gems GUI has explicit reversible +/-1, +/-4, +/-16, and +/-64 controls with a one-million cap.
        String quantitySource = Files.readString(Path.of("src/main/economy/GemsQuantity.java"));
        if (!economyMenuSource.contains("case MINUS_1_SLOT -> -1")
                || !economyMenuSource.contains("case MINUS_4_SLOT -> -4")
                || !economyMenuSource.contains("case MINUS_16_SLOT -> -16")
                || !economyMenuSource.contains("case MINUS_64_SLOT -> -64")
                || !economyMenuSource.contains("case PLUS_1_SLOT -> 1")
                || !economyMenuSource.contains("case PLUS_4_SLOT -> 4")
                || !economyMenuSource.contains("case PLUS_16_SLOT -> 16")
                || !economyMenuSource.contains("case PLUS_64_SLOT -> 64")
                || !economyMenuSource.contains("GemsQuantity.adjust")
                || !economyMenuSource.contains("EMERALD_BLOCK") || !economyMenuSource.contains("EXCHANGE_CONFIRM_SLOT")
                || !quantitySource.contains("maximumGems") || !quantitySource.contains("Math.max(1")) {
            throw new IllegalStateException("Gems purchase GUI must provide exact +/-1, +/-4, +/-16, +/-64 controls and a bounded confirmation.");
        }

        // verify /vault is a real premium command with persistent UUID storage and increasing slot tiers.
        String vaultServiceSource = Files.readString(Path.of("src/main/economy/VaultMenuService.java"));
        if (!pluginSource.contains("import azzam.core.economy.VaultMenuService;")
                || !pluginSource.contains("register(\"vault\"") || !pluginSource.contains("case \"vault\"")
                || !vaultServiceSource.contains("vaults.yml") && !pluginSource.contains("vaults.yml")
                || !ranks.get("vip").requiredPermissions().contains("azzamcore.vault")
                || !ranks.get("vip").requiredPermissions().contains("azzamcore.vault.rows.1")
                || !ranks.get("vipplus").requiredPermissions().contains("azzamcore.vault.rows.2")
                || !ranks.get("mvp").requiredPermissions().contains("azzamcore.vault.rows.3")
                || !ranks.get("mvpplus").requiredPermissions().contains("azzamcore.vault.rows.4")
                || !ranks.get("elite").requiredPermissions().contains("azzamcore.vault.rows.5")
                || !ranks.get("mythic").requiredPermissions().contains("azzamcore.vault.rows.6")) {
            throw new IllegalStateException("Premium /vault registration, persistence, and 9/18/27/36/45/54-slot tier permissions are incomplete.");
        }
        // verify every premium rank has an explicit purchase price and the GUI routes to the Gems-funded LuckPerms service.
        String rankCatalogSource = Files.readString(Path.of("src/main/rank/RankCatalog.java"));
        if (!rankCatalogSource.contains("price-gems") || !rankUpgradeSource.contains("public CompletableFuture<Result> purchase")
                || !rankUpgradeSource.contains("points.take") || !rankUpgradeSource.contains("points.give")
                || !economyMenuSource.contains("rankUpgradeService.purchase(player, rankId, points)")
                || economyMenuSource.contains("rank.benefits().stream().limit(3)")
                // verify the actual MiniMessage benefit formatting, not the legacy color-code renderer used before this GUI update.
                || !economyMenuSource.contains("for (String benefit : rank.benefits()) lore.add(\"<aqua>◆</aqua> <white>\" + benefit + \"</white>\")")
                || !economyMenuSource.contains("for (String benefit : rank.benefits()) confirmationLore.add(\"<aqua>◆</aqua> <white>\" + benefit + \"</white>\")")
                // the shared visual-only MiniMessage parser now renders all rank-menu names and lore safely.
                || !economyMenuSource.contains("MiniMessageText.parse(name)")
                || !economyMenuSource.contains("lore.stream().map(MiniMessageText::parse).toList()")) {
            throw new IllegalStateException("Gems rank-purchase flow and failure refund are required.");
        }
        // generic [SERVER] prefix has been removed from AzzamCore; unclassified replies use AzzamInfo.
        // every AzzamCore prefix bracket is white; dedicated action domains replace the generic SERVER label.
        if (pluginConfig.contains("prefix: \"<gray>[<white>SERVER<gray>] <reset>\"")
                || !pluginConfig.contains("info: \"<white>[<white>AzzamInfo<white>] <reset>\"")
                || !pluginConfig.contains("core-prefix: \"<white>[<white>AzzamCore<white>] <reset>\"")
                || !pluginConfig.contains("security: \"<white>[<white>AzzamSecurity<white>] <reset>\"")
                || !pluginConfig.contains("economy: \"<white>[<white>AzzamEconomy<white>] <reset>\"")
                || !pluginConfig.contains("shop: \"<white>[<white>AzzamShop<white>] <reset>\"")
                || !pluginConfig.contains("rewards: \"<white>[<white>AzzamRewards<white>] <reset>\"")
                || !pluginConfig.contains("voucher: \"<white>[<white>AzzamVoucher<white>] <reset>\"")
                || !pluginConfig.contains("ranks: \"<white>[<white>AzzamRanks<white>] <reset>\"")
                || !pluginSource.contains("sendDomain(sender, \"info\", message)")) {
            throw new IllegalStateException("Dedicated AzzamInfo fallback must replace the generic SERVER prefix.");
        }
        // rank purchases must be GUI-only; the menu confirmation is the single caller of the debit/assignment service.
        long rankPurchaseCallSites;
        // scan the new production source root after the src/main/core restructuring.
        try (var sourceFiles = Files.walk(Path.of("src/main/core"))) {
            rankPurchaseCallSites = sourceFiles.filter(path -> path.toString().endsWith(".java"))
                    .map(path -> { try { return Files.readString(path); } catch (Exception error) { throw new RuntimeException(error); } })
                    .filter(source -> source.contains("rankUpgradeService.purchase(player, rankId, points)"))
                    .count();
        }
        // use the embedded EssentialsX config snapshot for the starter-cash contract.
        String essentialsConfigBuild11 = readEmbeddedFixture("/fixtures/plugins/Essentials/config.yml");
        if (rankPurchaseCallSites != 1 || !economyMenuSource.contains("openRankConfirmation")
                || !pluginSource.contains("economyMenus.openRankShop(player)")
                || !essentialsConfigBuild11.contains("starting-balance: 0")
                || !essentialsConfigBuild11.contains("sell-multipliers:\n  default: 1.0")
                || essentialsConfigBuild11.contains("  double: 2.0") || essentialsConfigBuild11.contains("  triple: 3.0")) {
            throw new IllegalStateException("Gems rank purchase must be GUI-only and new-money sources must match the reduced cash policy.");
        }
        String shopPricingTestSource = Files.readString(Path.of("src/test/java/azzam/core/ShopPricingSelfTest.java"));
        if (!shopPricingTestSource.contains("ROTTEN_FLESH") || !shopPricingTestSource.contains("WHEAT_SEEDS")
                || !shopPricingTestSource.contains("GLOW_BERRIES")) {
            throw new IllegalStateException("Common renewable crops and mob-farm drops must be validated at the 12% resale cap.");
        }

        // build 11's new plugin integration permission tiers remain documented and correctly scoped.
        // Jobs pays 15% of base after the reduction, so the integration contract expects -85.0. I pin the actual result, not a vague promise that the payout is “reduced”.
        // keep external integration-note checks hermetic with small committed audit fixtures.
        String integrationDoc = readEmbeddedFixture("/fixtures/build-audit/docs/PLUGIN-INTEGRATION-BUILD11.md");
        String jobsDoc = readEmbeddedFixture("/fixtures/build-audit/docs/JOBS-REBORN-5.2.6.7.md");
        if (!integrationDoc.contains("Auction House 1.5.9") || !integrationDoc.contains("QuickShop-Hikari 6.3.0.6")
                || !integrationDoc.contains("CoreProtect 25.0") || !integrationDoc.contains("coreprotect.purge")
                || !jobsDoc.contains("Jobs Reborn 5.2.6.7") || !jobsDoc.contains("MONEY: -85.0")
                || !pluginManifest.contains("  - Jobs") || !ranks.get("default").requiredPermissions().contains("jobs.use")
                || !ranks.get("mythic").requiredPermissions().contains("jobs.max.8")) {
            throw new IllegalStateException("AuctionHouse, QuickShop-Hikari, CoreProtect and Jobs Reborn integration/configuration/permission notes are incomplete.");
        }


        // gate new bank-account creation on Rp 2,000 and at least two completed quests; legacy accounts remain valid.
        String bankNpcSource = Files.readString(Path.of("src/main/bank/BankNpcService.java"));
        String bankPolicySource = Files.readString(Path.of("src/main/bank/BankAccountUnlockPolicy.java"));
        String combatSource = Files.readString(Path.of("src/main/combat/CombatService.java"));
        String combatMathSource = Files.readString(Path.of("src/main/combat/CombatPolicyMath.java"));
        // use a distinct variable for the NPC world-search assertion; questSource is already used by the questline tests above. this check stays.
        String questNpcSource = Files.readString(Path.of("src/main/quest/QuestService.java"));
        // ensure naturally expired passive protection starts its cooldown and permanent MOD+ mode has a readable actionbar state.
        if (!combatSource.contains("expireVoluntaryPassive(player, now)")
                || !combatSource.contains("PASSIVE  •  PERMANENT")
                || !combatMathSource.contains("cooldownAfterPassiveExpiry")) {
            throw new IllegalStateException("Passive mode must start cooldown after natural expiry and show permanent passive mode without a timer overflow.");
        }
        if (!coreRuntimeConfig.contains("account-opening-fee: 2000")
                || !coreRuntimeConfig.contains("account-required-quests: 2")
                || !bankNpcSource.contains("BankAccountUnlockPolicy.canOpen")
                || !bankNpcSource.contains("bank.createAccount(player.getUniqueId())")
                || !bankPolicySource.contains("completedQuests >= Math.max(0, requiredQuests)")) {
            throw new IllegalStateException("Bank accounts must be created by the Banker NPC only after the configurable cash/quest gate.");
        }
        if (!pluginRuntimeSource.contains("removeNpc(kind)")
                || !questNpcSource.contains("for (org.bukkit.World world : Bukkit.getWorlds())")
                || !pluginRuntimeSource.contains("/azzamcore npc spawn banker [display name] | /azzamcore npc spawn town-steward|prospector|guard | /azzamcore npc remove <banker|town-steward|prospector|guard|all>")) {
            throw new IllegalStateException("DEV/console NPC removal must search all loaded worlds while NPC placement stays location-based.");
        }
        if (!combatSource.contains("onPlayerDamage(EntityDamageByEntityEvent event)")
                || !combatSource.contains("onCombatCommand(PlayerCommandPreprocessEvent event)")
                || !combatSource.contains("onCombatTeleport(PlayerTeleportEvent event)")
                || !combatSource.contains("applyCombatLogoutPenalty(player)")
                || !combatSource.contains("onPlayerDeath(PlayerDeathEvent event)")
                || !combatSource.contains("onCashNoteRedeem(PlayerInteractEvent event)")
                || !combatMathSource.contains("addCumulativeCooldown")
                || !combatMathSource.contains("clampDeathCashDrop")
                || !combatMathSource.contains("insideSquare")) {
            throw new IllegalStateException("Combat Mode, logout penalties, death cash notes, and square Danger Zone rules must be wired and testable.");
        }
        // enforce /heal and /feed cooldowns outside combat too, and only intercept self-targeted recovery commands. not buying it.
        int recoveryCommandGate = combatSource.indexOf("if (root.equals(\"heal\") || root.equals(\"feed\"))");
        // the command listener captures the sender once, so audit the current local-player guard rather than the former event getter form.
        int combatTagGate = combatSource.indexOf("if (!isCombatTagged(player)) return;", Math.max(0, recoveryCommandGate));
        if (recoveryCommandGate < 0 || combatTagGate < 0 || recoveryCommandGate > combatTagGate
                || !combatSource.contains("if (tokenCount != 1)")
                || !combatSource.contains("player.hasPermission(permission)")
                || !combatSource.contains("utility-cooldowns.\" + command + \"-until\"")) {
            throw new IllegalStateException("MVP /heal and /feed must be intercepted before the combat-tag early return, self-only, permission-checked, and cooldown-protected.");
        }
        if (!pluginRuntimeSource.contains("case \"rate\" -> handleRate")
                || !pluginRuntimeSource.contains("case \"shop-rate\" -> handleShopRate")
                || !pluginRuntimeSource.contains("resetManualRate()")
                || !pluginRuntimeSource.contains("resetManualPercent()")
                || !pluginRuntimeSource.contains("Only the server console can reset the Gems rate")
                || !pluginRuntimeSource.contains("Only the server console can reset shop rates")) {
            throw new IllegalStateException("Console-only UTC rate reset routes must remain available.");
        }

        System.out.println("Rank/economy checks passed (15 ranks including DEV/ownership inheritance, Gems rank purchases, persistent /vault, expanded homes/kits, daily/weekly rewards, new plugin integrations, moderation, and shop pricing).");
    }

    private static String kitSection(String yaml, String rank) {
        String marker = "  " + rank + ":";
        int start = yaml.indexOf(marker);
        if (start < 0) return "";
        Matcher nextRank = Pattern.compile("\\n  [a-z][a-z0-9-]*:\\n").matcher(yaml);
        nextRank.region(start + marker.length(), yaml.length());
        int end = nextRank.find() ? nextRank.start() : yaml.length();
        return yaml.substring(start, end);
    }

    private static String readEmbeddedFixture(String classpathResource) throws Exception {
        // source-only rank tests load tracked fixtures and never depend on sibling deployment directories.
        try (var input = RankBenefitsSelfTest.class.getResourceAsStream(classpathResource)) {
            if (input == null) throw new IllegalStateException("Missing embedded test fixture: " + classpathResource);
            return new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private static Map<String, RankData> parseRanks(String yaml) {
        Map<String, RankData> ranks = new LinkedHashMap<>();
        String current = null;
        int home = Integer.MIN_VALUE;
        List<String> parents = new ArrayList<>();
        Set<String> permissions = new LinkedHashSet<>();
        boolean readingPermissions = false;
        for (String line : yaml.split("\\R")) {
            // yAML comments and blank lines do not terminate an indentless required-permissions list.
            if (line.isBlank() || line.trim().startsWith("#")) continue;
            Matcher group = Pattern.compile("^  ([a-z][a-z0-9-]*):$").matcher(line);
            if (group.matches()) {
                if (current != null) ranks.put(current, new RankData(home, List.copyOf(parents), Set.copyOf(permissions)));
                current = group.group(1); home = Integer.MIN_VALUE; parents = new ArrayList<>();
                permissions = new LinkedHashSet<>(); readingPermissions = false;
                continue;
            }
            if (current == null) continue;
            Matcher homeMatcher = Pattern.compile("^    home-limit: (-?\\d+)$").matcher(line);
            if (homeMatcher.matches()) home = Integer.parseInt(homeMatcher.group(1));
            Matcher parentMatcher = Pattern.compile("^    parents: \\[(.*)]$").matcher(line);
            if (parentMatcher.matches() && !parentMatcher.group(1).isBlank()) {
                for (String parent : parentMatcher.group(1).split(",")) parents.add(parent.trim());
            }
            if (line.equals("    required-permissions:")) { readingPermissions = true; continue; }
            // accept YAML's valid indentless sequence under required-permissions, matching the shipped rank registry.
            if (line.startsWith("    ") && !line.startsWith("      ") && !line.equals("    required-permissions:")
                    && !line.startsWith("    - ")) readingPermissions = false;
            if (readingPermissions) {
                Matcher permission = Pattern.compile("^    - ([^ ]+)$").matcher(line);
                if (permission.matches()) permissions.add(permission.group(1).toLowerCase(java.util.Locale.ROOT));
            } else {
                Matcher inline = Pattern.compile("^    required-permissions: \\[(.*)]$").matcher(line);
                if (inline.matches() && !inline.group(1).isBlank()) {
                    for (String node : inline.group(1).split(",")) permissions.add(node.trim().toLowerCase(java.util.Locale.ROOT));
                }
            }
        }
        if (current != null) ranks.put(current, new RankData(home, List.copyOf(parents), Set.copyOf(permissions)));
        return ranks;
    }

    private static Set<String> lineage(String id, Map<String, RankData> ranks, Set<String> result) {
        if (!result.add(id)) return result;
        RankData rank = ranks.get(id);
        if (rank == null) throw new IllegalStateException("Missing rank definition: " + id);
        for (String parent : rank.parents()) lineage(parent, ranks, result);
        return result;
    }

    private static Map<String, Integer> parseEssentialsHomeLimits(String yaml) {
        Map<String, Integer> values = new LinkedHashMap<>();
        boolean inHomeBlock = false;
        for (String line : yaml.split("\\R")) {
            if (line.equals("sethome-multiple:")) { inHomeBlock = true; continue; }
            if (inHomeBlock && !line.startsWith("  ") && !line.isBlank()) break;
            if (inHomeBlock) {
                Matcher entry = Pattern.compile("^  ([a-z][a-z0-9-]*): (\\d+)$").matcher(line);
                if (entry.matches()) values.put(entry.group(1), Integer.parseInt(entry.group(2)));
            }
        }
        return values;
    }

    private static int countOccurrences(String value, String target) {
        int count = 0;
        int index = 0;
        while ((index = value.indexOf(target, index)) >= 0) { count++; index += target.length(); }
        return count;
    }
}

package azzam.core;


import org.bukkit.plugin.Plugin;
import azzam.core.util.MiniMessageText;
import azzam.core.economy.PlayerPointsBridge;
import azzam.core.achievement.AchievementService;
import azzam.core.jobs.JobsPerkService;
import azzam.core.tips.TipsService;
import azzam.core.economy.PlayerPointsCommandGuard;
import azzam.core.economy.EconomyMenuService;
// the additive non-rank Gems store; existing exchange and premium-rank menus remain in EconomyMenuService.
// import the existing persistent vault service from the economy package to resolve the Build 11 compile error.
import azzam.core.economy.VaultMenuService;
import azzam.core.economy.VaultBridge;
import azzam.core.bank.BankService;
import azzam.core.bank.BankMenuService;
import azzam.core.bank.BankNpcService;
import azzam.core.npc.NpcDialogueMenuService;
import azzam.core.npc.NpcPresentationService;
import azzam.core.npc.NpcLocationStore;
import azzam.core.quest.QuestService;
import azzam.core.combat.CombatService;
// register the MOD+ Mischief Protocol service under the protected /azzamcore root. a little defensive bookkeeping beats a large forensic exercise later.
import azzam.core.mischief.MischiefProtocolService;
import azzam.core.placeholder.AzzamPlaceholderExpansion;
import azzam.core.travel.TravelService;
import azzam.core.shop.BuyPriceRateService;
import azzam.core.shop.ShopBuyPriceFileService;
// apply the configurable PPN surcharge to Vault purchases after EconomyShopGUI finishes enabling.
import azzam.core.shop.ShopPurchaseTaxListener;
import azzam.core.reward.ClaimRewardService;
import azzam.core.moderation.ModerationRecordService;
import azzam.core.exchange.DailyRateService;
import azzam.core.exchange.ExchangeService;
import azzam.core.rank.LuckPermsRankAuditor;
import azzam.core.rank.MutedChatListener;
import azzam.core.rank.RankCatalog;
import azzam.core.rank.RankMuteService;
import azzam.core.rank.RankUpgradeService;
import azzam.core.storage.AtomicYamlStore;
import azzam.core.util.RupiahFormatter;
import azzam.core.voucher.VoucherExpiry;
import azzam.core.voucher.VoucherService;
import azzam.core.voucher.VoucherItemService;
import io.papermc.paper.ban.BanListType;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.luckperms.api.LuckPermsProvider;
import org.bukkit.BanEntry;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.Statistic;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerMoveEvent;
// intercept console /eco give so manual money grants use the same income nerf and cash/bank cap as other server rewards.
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.Location;
import org.bukkit.plugin.java.JavaPlugin;
import com.destroystokyo.paper.profile.PlayerProfile;
import org.bukkit.ban.IpBanList;
import org.bukkit.ban.ProfileBanList;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
// configured player messages accept MiniMessage while legacy ampersand text remains supported. provider failures can arrive after a debit; that is precisely when a cheerful assumption turns into bullshit and the player gets fucked twice.

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/** Main entry point for AZZAM SERVER's economy, ranks, vouchers, and moderation core. */
public final class AzzamCorePlugin extends JavaPlugin implements Listener {
    private static final DateTimeFormatter UTC_DISPLAY = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'").withZone(ZoneOffset.UTC);
    private static final Set<String> PREMIUM_RANKS = Set.of("vip", "vipplus", "mvp", "mvpplus", "elite", "mythic");
    private static final Pattern IPV4_SHAPE = Pattern.compile("^(?:[0-9]{1,3}\\.){3}[0-9]{1,3}$");
    private static final Pattern IPV6_SHAPE = Pattern.compile("^[0-9a-fA-F:]+$");

    // all Vault consumers route server-generated overflow to a separate bank ledger while cash remains capped.
    private VaultBridge economy;
    private PlayerPointsBridge points;
    private BankService bankService;
    private BankMenuService bankMenus;
    private BankNpcService bankNpcs;
    private NpcDialogueMenuService npcDialogueMenus;
    private NpcPresentationService npcPresentation;
    private NpcLocationStore npcLocations;
    private CombatService combat;
    // keep prank actions cosmetic and separate from the actual moderation/economy services.
    private MischiefProtocolService mischiefProtocol;
    private long cashCap;
    private QuestService quests;
    private TravelService travel;
    private DailyRateService rates;
    private ExchangeService exchanges;
    private EconomyMenuService economyMenus;
    // persistent custom /vault storage is separate from EssentialsX userdata and PlayerPoints balances.
    private VaultMenuService vaultMenus;
    private VoucherService vouchers;
    private VoucherItemService voucherItems;
    // the separate store service owns new Gems product categories and their purchase journal.
    private azzam.core.economy.GemsShopService gemsShop;
    private AchievementService achievements;
    private TipsService tips;
    // optional Jobs Reborn level-up integration persists and applies small profession perks. The callback receives a stable snapshot rather than a moving collection; the event system already has enough surprises.
    private JobsPerkService jobsPerks;
    private RankCatalog rankCatalog;
    private LuckPermsRankAuditor rankAuditor;
    private RankMuteService rankMuteService;
    private RankUpgradeService rankUpgradeService;
    // build 11 keeps shop-buy percentages, player rewards, and warning history in separate durable files. Separate ledgers make recovery less like sorting a box of mixed receipts after a power cut.
    private BuyPriceRateService shopBuyRates;
    // keep original shop buy values separate so manual and UTC rates never compound transformed prices. yesterday's adjusted dirt is not a legitimate input for today's diamond arithmetic.
    private ShopBuyPriceFileService shopBuyPriceFiles;
    // retain the optional EconomyShopGUI hook so /azzamcore reload can retry registration if the shop was unavailable.
    private ShopPurchaseTaxListener shopPurchaseTax;
    private ClaimRewardService claimRewards;
    private ModerationRecordService moderationRecords;
    private final Set<UUID> frozenPlayers = ConcurrentHashMap.newKeySet();
    // retain rate announcements made while the server is empty until the first player can receive them.
    private final List<DailyRateService.RateChange> pendingRateAnnouncements = new ArrayList<>();
    private final List<BuyPriceRateService.RateChange> pendingShopRateAnnouncements = new ArrayList<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        // register the join listener before daily-rate recovery can queue a startup announcement.
        Bukkit.getPluginManager().registerEvents(this, this);
        // ship the canonical rank registry once; never overwrite a server owner's manually maintained data file.
        File rankFile = new File(getDataFolder(), "rank-definitions.yml");
        if (!rankFile.exists()) saveResource("rank-definitions.yml", false);
        try {
            rankCatalog = RankCatalog.load(rankFile);
        } catch (IOException error) {
            getLogger().severe("Rank registry could not be loaded: " + error.getMessage());
            rankCatalog = null;
        }

        try {
            // wrap the existing Vault provider so every server deposit observes the cash cap and banks overflow.
            VaultBridge baseEconomy = VaultBridge.connect();
            points = PlayerPointsBridge.connect();
            bankService = new BankService(new AtomicYamlStore(getDataFolder().toPath().resolve("bank.yml")));
            cashCap = Math.max(1L, getConfig().getLong("economy.cash-cap", 1_000_000L));
            // all ordinary Vault income is reduced once at the provider boundary; player transfers and bank movements are exempt.
            double incomeMultiplier = Math.max(0.0, Math.min(1.0, getConfig().getDouble("economy.server-income-multiplier", 0.85)));
            economy = baseEconomy.installCashBankRouting(this, bankService, cashCap, incomeMultiplier);
            bankMenus = new BankMenuService(this, economy, bankService, cashCap);
            Bukkit.getPluginManager().registerEvents(bankMenus, this);
            // nPC conversations now use a shared chest-style GUI that Connect-managed Bedrock clients can interact with through standard inventory translation.
            npcDialogueMenus = new NpcDialogueMenuService();
            Bukkit.getPluginManager().registerEvents(npcDialogueMenus, this);
            travel = new TravelService(this, new AtomicYamlStore(getDataFolder().toPath().resolve("travel.yml")));
            Bukkit.getPluginManager().registerEvents(travel, this);
            // attach the broadcaster during rate-service construction so offline UTC-day changes are announced after restart.
            rates = new DailyRateService(this, new AtomicYamlStore(getDataFolder().toPath().resolve("state.yml")), this::announceRateChange);
            // persist the daily buy rate separately from the shop-base ledger so the two services cannot overwrite each other's YAML snapshots. I keep file ownership explicit; shared state is a slow-motion collision.
            // construct the rate store without rolling yet, so the live shop updater exists before any UTC change callback.
            shopBuyRates = new BuyPriceRateService(this, new AtomicYamlStore(getDataFolder().toPath().resolve("shop-buy-rate.yml")), null);
            shopBuyPriceFiles = new ShopBuyPriceFileService(this, new AtomicYamlStore(getDataFolder().toPath().resolve("shop-base-prices.yml")));
            // attach the visible-price updater before evaluating the UTC rollover, so a saved rate cannot leave menus showing yesterday's prices. I prefer a visible failure to a reassuring lie.
            shopBuyRates.setChangeListener(this::announceShopRateChange);
            shopBuyRates.rollIfUtcDayChanged();
            claimRewards = new ClaimRewardService(this, economy, new AtomicYamlStore(getDataFolder().toPath().resolve("reward-claims.yml")));
            moderationRecords = new ModerationRecordService(new AtomicYamlStore(getDataFolder().toPath().resolve("moderation.yml")));
            exchanges = new ExchangeService(this, rates, economy, points,
                    new AtomicYamlStore(getDataFolder().toPath().resolve("transactions.yml")),
                    new AtomicYamlStore(getDataFolder().toPath().resolve("exchange-cooldowns.yml")));
            economyMenus = new EconomyMenuService(this, rates, exchanges, points);
            Bukkit.getPluginManager().registerEvents(economyMenus, this);
            // open a rank-scaled persistent vault without requiring a third-party vault plugin.
            vaultMenus = new VaultMenuService(this, new AtomicYamlStore(getDataFolder().toPath().resolve("vaults.yml")));
            Bukkit.getPluginManager().registerEvents(vaultMenus, this);
            // defer shop-price updates and PPN event registration until the loadbefore EconomyShopGUI plugins have enabled.
            Bukkit.getScheduler().runTask(this, () -> {
                applyCurrentShopBuyRate();
                shopPurchaseTax = new ShopPurchaseTaxListener(this);
                if (getConfig().getBoolean("taxes.shop-purchases.enabled", true) && !shopPurchaseTax.register()) {
                    getLogger().warning("PPN is enabled but the EconomyShopGUI purchase hook could not be registered; Rupiah shop purchases will not receive the tax until the hook is available.");
                }
            });
            // disable PlayerPoints command executors at the command-map level and guard raw player/server command events; keep only its internal API.
            PlayerPointsCommandGuard pointsCommandGuard = new PlayerPointsCommandGuard();
            if (!pointsCommandGuard.disablePluginCommands()) {
                getLogger().warning("PlayerPoints command registrations were not found; event guards remain active, but verify aliases on staging.");
            }
            Bukkit.getPluginManager().registerEvents(pointsCommandGuard, this);

            if (Bukkit.getPluginManager().isPluginEnabled("LuckPerms") && rankCatalog != null) {
                var luckPerms = LuckPermsProvider.get();
                rankAuditor = new LuckPermsRankAuditor(luckPerms, rankCatalog);
                rankMuteService = new RankMuteService(this, luckPerms, rankCatalog,
                        getConfig().getString("moderation.max-player-mute-duration", "7d"));
                rankUpgradeService = new RankUpgradeService(this, luckPerms, rankCatalog);
                // configure the Gems rank shop only after LuckPerms rank upgrades are available.
                economyMenus.configureRankShop(rankCatalog, rankUpgradeService);
                // azzamCore supplies a live mute countdown while LPC continues enforcing the lpc.muted permission. The timer is presentation; the permission is enforcement. I keep the security decision out of the pretty text.
                Bukkit.getPluginManager().registerEvents(new MutedChatListener(this, rankMuteService), this);
            }
            // the NPC questline uses the same capped Vault cash route, internal Gems balance, and safe premium-rank service.
            // npc.yml is a separate durable placement registry; it never shares or overwrites player quest/bank state.
            npcLocations = new NpcLocationStore(new AtomicYamlStore(getDataFolder().toPath().resolve("npc.yml")));
            quests = new QuestService(this, new AtomicYamlStore(getDataFolder().toPath().resolve("quests.yml")), economy, points, rankUpgradeService, npcDialogueMenus, npcLocations);
            Bukkit.getPluginManager().registerEvents(quests, this);
            // the Banker NPC uses the same Bedrock-compatible dialogue GUI as the three named quest NPCs.
            bankNpcs = new BankNpcService(this, bankService, quests, economy, bankMenus, npcDialogueMenus, npcLocations);
            Bukkit.getPluginManager().registerEvents(bankNpcs, this);
            // saved NPC positions are restored on every restart; only deleting/re-setting the reference changes npc.yml.
            quests.restoreConfiguredNpcs();
            bankNpcs.restoreConfiguredNpc();
            // one shared listener hardens all tagged NPCs against damage and adds optional per-player-only head tracking.
            npcPresentation = new NpcPresentationService(this);
            Bukkit.getPluginManager().registerEvents(npcPresentation, this);
            npcPresentation.start();
            // combat tags, passive protection, danger zones, combat-log debt and unique cash notes share one persistent state file.
            combat = new CombatService(this, new AtomicYamlStore(getDataFolder().toPath().resolve("combat.yml")), bankService, economy);
            Bukkit.getPluginManager().registerEvents(combat, this);
            // the Mischief Protocol is initialized as a cosmetic-only module and is reachable only through the MOD+ root exception.
            mischiefProtocol = new MischiefProtocolService();
            // report whether PlaceholderAPI accepted AzzamCore's expansion so unresolved TAB values are diagnosable at startup.
            if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
                AzzamPlaceholderExpansion expansion = new AzzamPlaceholderExpansion(this, bankService, economy);
                if (expansion.register()) {
                    getLogger().info("Registered PlaceholderAPI expansion 'azzamcore' (cash_balance_formatted, bank_balance_formatted).");
                } else {
                    getLogger().warning("PlaceholderAPI is enabled, but it rejected the 'azzamcore' expansion; cash/bank placeholders will remain unresolved.");
                }
            } else {
                getLogger().info("PlaceholderAPI is not installed; AzzamCore cash/bank placeholders are inactive.");
            }
            vouchers = new VoucherService(this, economy, points, rankUpgradeService,
                    new AtomicYamlStore(getDataFolder().toPath().resolve("vouchers.yml")));
            // physical enchanted paper vouchers use the same single-use ledger and a durable queue for offline recipients.
            voucherItems = new VoucherItemService(this, vouchers,
                    new AtomicYamlStore(getDataFolder().toPath().resolve("pending-voucher-deliveries.yml")));
            Bukkit.getPluginManager().registerEvents(voucherItems, this);
            // construct the new store after the physical voucher service so voucher products reuse its ledger/delivery queue.
            gemsShop = new azzam.core.economy.GemsShopService(this, points, voucherItems, economyMenus,
                    new AtomicYamlStore(getDataFolder().toPath().resolve("gems-store-purchases.yml")));
            Bukkit.getPluginManager().registerEvents(gemsShop, this);
            economyMenus.configureGemsShop(gemsShop);
            // create the 250-tier achievement catalogue with a separate progress ledger; rewards are claimed manually.
            achievements = new AchievementService(this, economy, points,
                    new AtomicYamlStore(getDataFolder().toPath().resolve("achievements.yml")),
                    new AtomicYamlStore(getDataFolder().toPath().resolve("achievement-progress.yml")));
            Bukkit.getPluginManager().registerEvents(achievements, this);
            bankMenus.setAchievementService(achievements);
            quests.setAchievementService(achievements);
            // public clickable tips rotate every five minutes without requiring a premium rank.
            tips = new TipsService(this);
            tips.start();
            // jobs Reborn remains the job/XP backend; AzzamCore only adds level-based utility perks.
            jobsPerks = new JobsPerkService(this, new AtomicYamlStore(getDataFolder().toPath().resolve("job-perks.yml")));
            jobsPerks.start();
        } catch (Exception error) {
            getLogger().severe("AzzamCore could not connect to its required providers or load persistent state: " + error.getMessage());
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        // paper BasicCommand registrations provide real command labels, per-command permissions, and argument suggestions.
        register("gems", "View your Gems balance and open the exchange menu.", null);
        register("exchangegems", "Exchange Rupiah into Gems using the current UTC daily rate.", null);
        // expose the live Gems rank-purchase shop as a standalone command as well as a main-menu button.
        register("rankshop", "Open the Gems premium rank shop.", null);
        // the MVP+ and higher receive persistent rank-scaled personal storage through /vault.
        register("vault", "Open your personal premium vault.", "azzamcore.vault");
        register("redeem", "Redeem a single-use random voucher code.", null);
        register("daily", "Claim the current UTC daily cash and supply reward.", null);
        register("weekly", "Claim the current ISO-weekly cash and supply reward.", null);
        // bank separates spendable Vault cash from persistent savings; /paycash is the only player cash-transfer command.
        register("bank", "Open your bank account and move money between cash and bank.", null);
        // /dropcash creates a persistent, redeemable cash note without requiring a PvP death.
        register("dropcash", "Drop a redeemable cash note from your spendable cash balance.", null);
        register("paycash", "Transfer spendable cash to a nearby player within daily limits.", null);
        // nPC quest boards, spawn and RTP are public server progression/travel commands. Each route has an explicit permission owner; guessing who should receive a command is a support-ticket factory.
        register("quests", "Open your quest journal and claim NPC quest rewards.", null);
        // the 250-milestone achievement hall is open to every player and rewards require a manual claim.
        register("achievements", "Browse and manually claim achievement rewards.", null);
        // /passive is the public opt-in PvP protection toggle; actual protection is enforced by CombatService.
        register("passive", "Toggle temporary PvP protection.", "azzamcore.passive");
        register("spawn", "Teleport to the configured server spawn.", null);
        register("rtp", "Teleport to a random safe location inside the world border.", null);
        // register the custom /fly command for VIP+ spawn flight and MOD+ unrestricted flight/speed controls. Rank semantics stay explicit; a wildcard should not quietly decide who gets airborne.
        register("fly", "Toggle rank-based flight or set MOD+ flight speed.", "azzamcore.fly");
        // premium members receive private playtime and last-seen utilities backed by Bukkit player data.
        // /playtime is a public utility available to every player, not a premium permission. Nickel-and-diming a clock would be a grim little business model.
        register("playtime", "View your accumulated survival playtime.", null);
        register("seen", "View when another player was last online.", "azzamcore.seen");
        register("warn", "Record a rank-protected player warning.", "azzamcore.warn");
        register("warnings", "Inspect a player's warning history.", "azzamcore.warnings");
        register("clearwarnings", "Clear a player's warning history.", "azzamcore.clearwarnings");
        // /unwarn removes the most recent warning without erasing the full moderation history.
        register("unwarn", "Remove the most recent warning from a lower-ranked player.", "azzamcore.unwarn");
        register("freeze", "Freeze a lower-ranked online player in place.", "azzamcore.freeze");
        register("unfreeze", "Unfreeze a player.", "azzamcore.freeze");
        register("clearchat", "Clear public chat for every online player.", "azzamcore.clearchat");
        // expose cosmetic-only fake chat messages and harmless visual scares to MOD+ staff. the prank surface stays cosmetic; the moment a fake permission becomes real authority, the joke has gone completely off the rails.
        // the sensitive command root is OP/console by default and explicitly granted to DEV.
        register("azzamcore", "AZZAM SERVER administration: rate, shop-rate, rewards, vouchers, transactions, ranks, quests, and debug.", "azzamcore.admin");
        register("mute", "Temporarily apply the standalone MUTED rank overlay.", "azzamcore.mute");
        register("unmute", "Remove a player's temporary MUTED overlay.", "azzamcore.unmute");
        register("kick", "Kick a lower-ranked online player.", "azzamcore.kick");
        register("tempban", "Temporarily ban a lower-ranked player.", "azzamcore.tempban");
        // register the hyphenated spelling as a native Paper command so it receives the same dispatch and permission handling as the plain form. an alias that works only on Tuesdays is not compatibility.
        register("temp-ban", "Temporarily ban a lower-ranked player.", "azzamcore.tempban");
        register("ban", "Permanently ban a lower-ranked player.", "azzamcore.ban");
        register("ban-ip", "Ban a player's current IP address or a literal IP from console.", "azzamcore.banip");
        register("unban", "Remove a player-profile ban.", "azzamcore.unban");
        register("unban-ip", "Remove an IP-address ban.", "azzamcore.unbanip");

        // schedule the same read-only rank/plugin audit from the console after every plugin has registered permissions.
        scheduleStartupRankAudit();
        scheduleNextUtcRollover();
        // diagnose /shop ownership without registering or overriding a command owned by another plugin.
        Bukkit.getScheduler().runTaskLater(this, this::diagnoseShopCommandOwnership, 20L);
        // startup rate logs use the same Indonesian currency formatter as chat and GUI displays.
        getLogger().info("AzzamCore enabled. Current UTC date/time: " + UTC_DISPLAY.format(Instant.now())
                + "; rate: " + RupiahFormatter.format(rates.currentRate()) + " per Gem.");
    }

    @Override
    public void onDisable() {
        // flush batched achievements before restoring the original Vault provider. i am keeping this branch explicit; clever compression would make the failure mode harder to see.
        if (achievements != null) achievements.shutdown();
        // flush the Jobs perk ledger on disable as well as at each milestone; the last batch must survive an ordinary stop. shutdown is not an excuse to lose somebody's progress.
        if (jobsPerks != null) jobsPerks.saveNow();
        // remove the highest-priority Vault wrapper on disable so the original economy provider becomes active again. a dead wrapper hanging around after shutdown is a nasty way to leave somebody else's economy in a half-owned state.
        Bukkit.getServicesManager().unregisterAll(this);
    }

    // automatically run /azzamcore rank audit at startup, with a configurable delay for late permission registration. permission registration waits for the plugin zoo to wake up; trusting perfect startup order is a rookie mistake.
    // the DEV access is based on actual LuckPerms group membership, never a wildcard-implied permission. A wildcard is not proof of group membership, however convenient that fiction might look.
    private boolean isDevPlayer(CommandSender sender) {
        if (!(sender instanceof Player player) || !Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) return false;
        try {
            var luckPerms = LuckPermsProvider.get();
            var user = luckPerms.getPlayerAdapter(Player.class).getUser(player);
            return user.getPrimaryGroup().equalsIgnoreCase("dev")
                    || user.getInheritedGroups(user.getQueryOptions()).stream()
                    .anyMatch(group -> group.getName().equalsIgnoreCase("dev"));
        } catch (RuntimeException error) {
            getLogger().warning("Could not verify DEV membership for /azzamcore; access denied safely: " + error.getMessage());
            return false;
        }
    }

    private boolean canUseCoreCommand(CommandSender sender) {
        return CoreCommandAccessPolicy.canUse(isConsole(sender), sender.isOp(), isDevPlayer(sender));
    }

    // block direct and namespaced command-preprocess paths even if another plugin's command whitelist allows them. a namespaced alias is the same command in a different hat; I am still making it use the same locked door.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRestrictedCoreCommand(PlayerCommandPreprocessEvent event) {
        if (!isAzzamCoreRoot(event.getMessage()) || canUseCoreInvocation(event.getPlayer(), event.getMessage())) return;
        event.setCancelled(true);
        sendCore(event.getPlayer(), "You do not have permission to access AzzamCore administration.");
    }

    // remove the private root from the client command tree so unauthorized players do not see it in command suggestions. Hiding a command is cosmetic; the execution gate is the lock, and I do not confuse the two.
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerCommandSend(PlayerCommandSendEvent event) {
        // the MOD+ retain the root command in their client command tree only because /azzamcore troll is permitted. The exception ends at that subcommand; I am not lending staff the admin hallway key.
        if (canUseCoreCommand(event.getPlayer()) || hasMischiefAccess(event.getPlayer())) return;
        event.getCommands().removeIf(command -> command.equalsIgnoreCase("azzamcore")
                || command.equalsIgnoreCase("azzamcore:azzamcore"));
    }

    private boolean isAzzamCoreRoot(String rawCommand) {
        if (rawCommand == null || !rawCommand.startsWith("/")) return false;
        String root = rawCommand.substring(1).trim().split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        return root.equals("azzamcore") || root.equals("azzamcore:azzamcore");
    }

    // the MOD+ may enter the root only for its cosmetic Mischief Protocol subcommand; console/OP/DEV retain normal access. widen this and a harmless prank permission becomes a real command bypass; that is security bullshit.
    private boolean hasMischiefAccess(CommandSender sender) {
        return CoreCommandAccessPolicy.canSeeRoot(isConsole(sender), sender.isOp(), isDevPlayer(sender), sender.hasPermission("azzamcore.troll"));
    }

    // parse the root invocation so the narrow /azzamcore troll exception never unlocks help or admin subcommands. I check the selected subcommand, not the user's confidence that they typed something harmless.
    private boolean canUseCoreInvocation(CommandSender sender, String rawCommand) {
        if (canUseCoreCommand(sender)) return true;
        if (rawCommand == null || !rawCommand.startsWith("/")) return false;
        String[] parts = rawCommand.substring(1).trim().split("\\s+");
        if (parts.length < 2
                || !(parts[0].equalsIgnoreCase("azzamcore") || parts[0].equalsIgnoreCase("azzamcore:azzamcore"))) return false;
        return CoreCommandAccessPolicy.canUseInvocation(isConsole(sender), sender.isOp(), isDevPlayer(sender),
                sender.hasPermission("azzamcore.troll"), java.util.Arrays.copyOfRange(parts, 1, parts.length));
    }

    // BasicCommand.canUse receives no arguments, so MOD+ reach the root and the executor checks the selected subcommand. Paper asks early; I wait for an actual argument before deciding what is allowed.
    private boolean canUseCoreInvocation(CommandSender sender, String[] args) {
        return CoreCommandAccessPolicy.canUseInvocation(isConsole(sender), sender.isOp(), isDevPlayer(sender),
                sender.hasPermission("azzamcore.troll"), args);
    }


    // identify /shop claimants, including DeluxeMenus aliases, without changing registration. I trust the live owner more than the loudest plugin descriptor.
    private void diagnoseShopCommandOwnership() {
        // report the live Bukkit command owner as well as plugin.yml declarations and DeluxeMenus aliases. A descriptor is a promise; runtime ownership is the thing that actually answers players.
        PluginCommand liveShopCommand = Bukkit.getPluginCommand("shop");
        if (liveShopCommand != null) {
            getLogger().info("Bukkit currently resolves /shop to plugin command owner: "
                    + liveShopCommand.getPlugin().getName() + ".");
        }
        // compare QuickShop-Hikari's permanent root with its configurable /shop alias so the shared route is diagnosed accurately. an operator can rename the alias; hard-coding the default would make the audit confidently wrong, which is worse than saying nothing.
        PluginCommand liveQuickShopCommand = Bukkit.getPluginCommand("quickshop");
        if (liveQuickShopCommand != null) {
            getLogger().info("Bukkit currently resolves /quickshop to plugin command owner: "
                    + liveQuickShopCommand.getPlugin().getName() + ".");
        }
        Plugin quickShop = Bukkit.getPluginManager().getPlugin("QuickShop-Hikari");
        if (quickShop != null && quickShop.isEnabled()) {
            File quickShopConfigFile = new File(quickShop.getDataFolder(), "config.yml");
            if (quickShopConfigFile.isFile()) {
                org.bukkit.configuration.file.YamlConfiguration quickShopConfig =
                        org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(quickShopConfigFile);
                List<String> prefixes = quickShopConfig.getStringList("custom-commands");
                getLogger().info("QuickShop-Hikari command aliases: /quickshop is permanent; custom-commands=" + prefixes + ".");
                if (prefixes.stream().anyMatch(alias -> alias.equalsIgnoreCase("shop"))) {
                    getLogger().info("/shop and /quickshop intentionally reach the same QuickShop-Hikari command. Remove 'shop' from custom-commands and restart to separate them.");
                }
            }
        }
        List<String> declaredOwners = new ArrayList<>();
        for (var candidate : Bukkit.getPluginManager().getPlugins()) {
            // ignore disabled plugins so startup diagnostics report only possible live command owners. a disabled plugin cannot own a command at runtime; I am not filing reports against ghosts.
            if (candidate == this || !candidate.isEnabled()) continue;
            Map<String, Map<String, Object>> commands = candidate.getDescription().getCommands();
            if (commands == null) continue;
            for (var entry : commands.entrySet()) {
                if (entry.getKey().equalsIgnoreCase("shop") || aliasesContainShop(entry.getValue().get("aliases"))) {
                    declaredOwners.add(candidate.getName() + " (plugin.yml command " + entry.getKey() + ")");
                }
            }
        }
        if (!declaredOwners.isEmpty()) {
            getLogger().warning("/shop is declared by: " + String.join(", ", declaredOwners) + ". AzzamCore does not register /shop.");
        }
        // report EconomyShopGUI's own /shop enable flag and aliases, since a help response can mean its command is disabled or renamed. Runtime aliases are plugin-owned state; stale names are command cruft, not folklore.
        Plugin economyShopGui = Bukkit.getPluginManager().getPlugin("EconomyShopGUI");
        if (economyShopGui == null) economyShopGui = Bukkit.getPluginManager().getPlugin("EconomyShopGUI-Premium");
        if (economyShopGui != null && economyShopGui.isEnabled()) {
            File shopConfigFile = new File(economyShopGui.getDataFolder(), "config.yml");
            if (shopConfigFile.isFile()) {
                org.bukkit.configuration.file.YamlConfiguration shopConfig =
                        org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(shopConfigFile);
                boolean shopCommandEnabled = shopConfig.getBoolean("commands.shop", true);
                List<String> shopAliases = shopConfig.getStringList("shop-commands");
                getLogger().info("EconomyShopGUI /shop config: commands.shop=" + shopCommandEnabled
                        + ", shop-commands=" + (shopAliases.isEmpty() ? "<default: shop>" : shopAliases) + ".");
                if (!shopCommandEnabled) {
                    getLogger().warning("EconomyShopGUI has commands.shop=false; its /shop command is disabled. Enable it in plugins/EconomyShopGUI/config.yml if EconomyShopGUI should provide /shop.");
                } else if (!shopAliases.isEmpty() && shopAliases.stream().noneMatch(alias -> alias.equalsIgnoreCase("shop"))) {
                    getLogger().warning("EconomyShopGUI is enabled but shop-commands does not include 'shop'. Add 'shop' to that list if /shop should open EconomyShopGUI.");
                }
            } else {
                getLogger().warning("EconomyShopGUI config.yml was not found; could not inspect its /shop enable flag or aliases.");
            }
        } else {
            getLogger().warning("EconomyShopGUI is not enabled; AzzamCore cannot provide its /shop command or menu.");
        }
        // inspect commands.yml aliases because they can override /shop independently of plugin.yml. Runtime ownership wins; metadata is not the final word, no matter how official it looks.
        File commandsFile = new File(getDataFolder().getParentFile().getParentFile(), "commands.yml");
        if (commandsFile.isFile()) {
            org.bukkit.configuration.file.YamlConfiguration commandsConfig =
                    org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(commandsFile);
            Object shopAlias = commandsConfig.get("aliases.shop");
            if (shopAlias != null) {
                getLogger().warning("Server commands.yml defines aliases.shop=" + shopAlias
                        + ". This alias can override the registered /shop command; verify it points to the intended shop plugin.");
            }
        }
        Plugin deluxeMenus = Bukkit.getPluginManager().getPlugin("DeluxeMenus");
        if (deluxeMenus != null && deluxeMenus.isEnabled()) {
            File menuFolder = new File(deluxeMenus.getDataFolder(), "gui_menus");
            if (menuFolder.isDirectory()) {
                try (var files = java.nio.file.Files.walk(menuFolder.toPath())) {
                    files.filter(java.nio.file.Files::isRegularFile)
                            .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".yml"))
                            .forEach(path -> {
                                org.bukkit.configuration.file.YamlConfiguration menu = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(path.toFile());
                                if (aliasesContainShop(menu.get("open_command")) || aliasesContainShop(menu.get("open_commands"))) {
                                    getLogger().warning("DeluxeMenus menu config appears to claim /shop: " + menuFolder.toPath().relativize(path) + ". Check or remove its shop open_command if EconomyShopGUI should own /shop.");
                                }
                            });
                } catch (java.io.IOException error) {
                    getLogger().warning("Could not inspect DeluxeMenus menu aliases for /shop: " + error.getMessage());
                }
            }
        }
        if (declaredOwners.isEmpty()) {
            getLogger().info("No enabled plugin.yml declaration for /shop was found. If /shop still opens the wrong menu, check plugins that register commands from config files (including DeluxeMenus); AzzamCore does not replace it.");
        }
    }

    private static boolean aliasesContainShop(Object aliases) {
        if (aliases == null) return false;
        if (aliases instanceof Iterable<?> values) {
            for (Object value : values) if (isShopAlias(value)) return true;
            return false;
        }
        return isShopAlias(aliases);
    }

    private static boolean isShopAlias(Object value) {
        if (value == null) return false;
        String alias = value.toString().trim().toLowerCase(Locale.ROOT);
        if (alias.startsWith("/")) alias = alias.substring(1);
        return alias.equals("shop");
    }

    private void scheduleStartupRankAudit() {
        if (!getConfig().getBoolean("audit.run-on-startup", true)) return;
        long delayTicks = Math.max(1L, getConfig().getLong("audit.startup-delay-ticks", 60L));
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (!isEnabled()) return;
            getLogger().info("Running automatic startup command: /azzamcore rank audit");
            handleRank(Bukkit.getConsoleSender(), new String[]{"audit"});
        }, delayTicks);
    }

    private void announceRateChange(DailyRateService.RateChange change) {
        // retain rate-change notices when the server has no players online; the next join becomes their delivery point. I queue rather than discard them.
        if (Bukkit.getOnlinePlayers().isEmpty()) {
            pendingRateAnnouncements.add(change);
            getLogger().info("Queued a " + change.source() + " Gems rate announcement until a player joins.");
            return;
        }
        broadcastRateChange(change);
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (!pendingRateAnnouncements.isEmpty()) {
            // drain the queued notices on the first join and use the normal broadcaster for each one. a delayed message beats a vanished one.
            List<DailyRateService.RateChange> pending = new ArrayList<>(pendingRateAnnouncements);
            pendingRateAnnouncements.clear();
            pending.forEach(this::broadcastRateChange);
        }
        if (!pendingShopRateAnnouncements.isEmpty()) {
            // deliver shop buy-price rollover notices independently from the Gems currency-rate notices. Different ledgers get different event identities; one broadcast label must not impersonate another.
            List<BuyPriceRateService.RateChange> pending = new ArrayList<>(pendingShopRateAnnouncements);
            pendingShopRateAnnouncements.clear();
            pending.forEach(this::broadcastShopRateChange);
        }
    }

    private void broadcastRateChange(DailyRateService.RateChange change) {
        boolean manual = "console-manual".equalsIgnoreCase(change.source());
        boolean reset = "console-reset".equalsIgnoreCase(change.source());
        // manual overrides, UTC resets, and daily rolls have distinct public messages. I want the operator to know which action happened without interrogating three config files.
        String key = manual ? "messages.rate-manual-broadcast" : reset ? "messages.rate-reset-broadcast" : "messages.rate-daily-broadcast";
        String fallback = manual
                ? "<yellow>The exchange rate was manually changed to <gold>%rate% <gray>per Gem."
                : reset ? "<yellow>The Gems exchange rate was restored to today's automatic UTC value: <gold>%rate%<gray>."
                : "<gray>Today's Gems exchange rate is now <yellow>%rate% <gray>per Gem (<white>%date% UTC<gray>).";
        String message = getConfig().getString(key, fallback)
                .replace("%rate%", RupiahFormatter.format(change.newRate()))
                .replace("%previous_rate%", RupiahFormatter.format(change.previousRate()))
                .replace("%date%", change.utcDate());
        // label exchange-rate announcements with the economy system rather than the generic broadcast alias. logs need to name the ledger that changed, not toss every money event into one anonymous bucket.
        broadcastDomain("economy", message);
        getLogger().info("Broadcast " + (manual ? "manual" : "daily") + " Gems rate change: "
                + RupiahFormatter.format(change.previousRate()) + " -> " + RupiahFormatter.format(change.newRate()));
    }


    private void announceShopRateChange(BuyPriceRateService.RateChange change) {
        // manual and UTC rate changes start from the saved base ledger before reloading live menus. Yesterday's transformed price is not an input; compounding it would be financial bullshit.
        // derive the sell side from the current buy basis and its independent 128–132% factor. the base ledger stays sacred; I am not feeding transformed output back into itself.
        applyShopBuyRate(change.newPercent(), shopBuyRates.effectiveSellPercent());
        // manual shop-rate edits and automatic UTC changes use distinct messages and never disappear while the server is empty. The audit trail needs to tell a human which kind of change actually happened.
        if (Bukkit.getOnlinePlayers().isEmpty()) {
            pendingShopRateAnnouncements.add(change);
            getLogger().info("Queued a shop buy-price rate announcement until a player joins.");
            return;
        }
        broadcastShopRateChange(change);
    }

    // initialize all displayed shop item prices from the persisted percentage after both plugins have enabled. Both providers must be awake before I touch the catalogue; racing plugin startup is a pointless little sport.
    private void applyCurrentShopBuyRate() {
        if (shopBuyRates != null) applyShopBuyRate(shopBuyRates.currentPercent(), shopBuyRates.effectiveSellPercent());
    }

    // apply the already selected buy and sell percentages to the live shop files exactly once. this is the file-update step, not another pricing calculation.
    private void applyShopBuyRate(BigDecimal buyPercent, BigDecimal effectiveSellPercent) {
        if (shopBuyPriceFiles == null) return;
        try {
            ShopBuyPriceFileService.ApplyResult result = shopBuyPriceFiles.apply(buyPercent, effectiveSellPercent);
            if (!result.shopFound()) {
                getLogger().warning("EconomyShopGUI is not loaded; the buy-price rate is saved but live shop files were not changed.");
                return;
            }
            if (result.filesChanged() > 0) {
                if (!shopBuyPriceFiles.reloadEconomyShopGui()) {
                    getLogger().warning("Shop prices were rewritten but /sreload was not registered; perform a full restart or reload EconomyShopGUI manually.");
                }
            }
            getLogger().info("Applied shop rates: buy=" + buyPercent.stripTrailingZeros().toPlainString()
                    + "%, effective-sell=" + effectiveSellPercent.stripTrailingZeros().toPlainString() + "%; "
                    + result.buyEntries() + " buy and " + result.sellEntries() + " sell entries across "
                    + result.filesScanned() + " files; " + result.pricesChanged() + " prices changed in "
                    + result.filesChanged() + " files.");
        } catch (IOException | RuntimeException error) {
            getLogger().severe("Could not apply the live EconomyShopGUI buy-price rate: " + error.getMessage());
        }
    }

    private void broadcastShopRateChange(BuyPriceRateService.RateChange change) {
        boolean manual = "manual".equalsIgnoreCase(change.source());
        boolean reset = "console-reset".equalsIgnoreCase(change.source());
        // send a console reset notice only after the persisted reset succeeds. a reset acknowledgement should describe a completed write, not my optimism about one.
        String key = manual ? "messages.shop-rate-manual-broadcast" : reset ? "messages.shop-rate-reset-broadcast" : "messages.shop-rate-daily-broadcast";
        String fallback = manual
                ? "<yellow>Shop buy rate changed to <gold>%rate%%<gray>; sell variation <gold>%sell_adjustment%%<gray>."
                : reset ? "<yellow>Shop rates restored to today's automatic UTC values: buy <gold>%rate%%<gray>; sell adjustment <gold>%sell_adjustment%%<gray>."
                : "<gray>Shop buy rate is <yellow>%rate%%<gray>; sell variation <yellow>%sell_adjustment%% <gray>(<white>%date% UTC<gray>).";
        String message = getConfig().getString(key, fallback)
                .replace("%rate%", change.newPercent().stripTrailingZeros().toPlainString())
                .replace("%previous_rate%", change.previousPercent().stripTrailingZeros().toPlainString())
                .replace("%sell_adjustment%", change.newSellAdjustmentPercent().stripTrailingZeros().toPlainString())
                .replace("%date%", change.utcDate());
        // give shop-rate announcements their own idempotency key. a retry must not clone the notice because the scheduler had a rough morning.
        broadcastDomain("shop", message);
        getLogger().info("Shop rates changed: buy " + change.previousPercent().toPlainString()
                + "% -> " + change.newPercent().toPlainString() + "%; sell adjustment "
                + change.previousSellAdjustmentPercent().toPlainString() + "% -> "
                + change.newSellAdjustmentPercent().toPlainString() + "% (" + change.source() + ").");
    }

    private void register(String label, String description, String permission) {
        // use Paper's native registration to replace conflicting Essentials moderation labels. I prefer the supported seam to patching somebody else's command table.
        registerCommand(label, description, new RegisteredCommand(label, permission));
    }

    private void scheduleNextUtcRollover() {
        long delayMillis = rates.millisecondsUntilNextUtcMidnight();
        long delayTicks = Math.max(1L, (delayMillis + 49L) / 50L);
        Bukkit.getScheduler().runTaskLater(this, this::runUtcRolloverCheck, delayTicks);
    }

    private void runUtcRolloverCheck() {
        try {
            // UTC remains the sole rollover clock; local Windows/Jakarta timezone settings are never consulted. The machine timezone can be whatever the owner needs; the ledger does not get dragged into that argument.
            rates.rollIfUtcDayChanged();
            shopBuyRates.rollIfUtcDayChanged();
            scheduleNextUtcRollover();
        } catch (IOException error) {
            getLogger().severe("Could not persist the UTC exchange rollover; retrying in one second: " + error.getMessage());
            Bukkit.getScheduler().runTaskLater(this, this::runUtcRolloverCheck, 20L);
        }
    }

    private final class RegisteredCommand implements BasicCommand {
        private final String label;
        private final String permission;

        private RegisteredCommand(String label, String permission) {
            this.label = label;
            this.permission = permission;
        }

        @Override
        public boolean canUse(CommandSender sender) {
            // /azzamcore uses a command-specific hard gate; MOD+ can enter only with azzamcore.troll, while execution restricts them to that subcommand. MOD+ gets one named route, not a skeleton key; I am not broadening the permission by accident.
            if (label.equals("azzamcore")) {
                return canUseCoreCommand(sender) || hasMischiefAccess(sender);
            }
            // bukkit operators receive the same AzzamCore command access regardless of their LuckPerms rank. the OP path is independent of LuckPerms inheritance, and I want that distinction to stay visible.
            return permission == null || isConsole(sender) || sender.isOp() || sender.hasPermission(permission);
        }

        @Override
        public void execute(CommandSourceStack source, String[] args) {
            CommandSender sender = source.getSender();
            // enforce the same root-command restriction at execution time as a defense in depth check. suggestion visibility and execution authority are separate jobs; I would be daft to trust the pretty list.
            if (label.equals("azzamcore") && !canUseCoreInvocation(sender, args)) {
                sendCore(sender, "You do not have permission to access that AzzamCore command.");
                return;
            }
            debug("command=" + label + " sender=" + sender.getName() + " utc=" + UTC_DISPLAY.format(Instant.now()) + " args=" + safeArgs(label, args));
            switch (label) {
                case "gems" -> handleGems(sender, args);
                case "exchangegems" -> handleExchange(sender, args);
                // the standalone rank shop command shares the menu entry point used by /gems. one menu implementation is enough; I do not need two copies to drift apart over something as silly as a button label.
                case "rankshop" -> handleRankShop(sender, args);
                // personal vaults are stored by UUID and exposed only to ranks with explicit vault permissions. UUID ownership outlives the display name; I have no reason to make persistent identity follow a nickname.
                case "vault" -> handleVault(sender, args);
                case "redeem" -> handleRedeem(sender, args);
                case "daily" -> handleReward(sender, args, false);
                case "weekly" -> handleReward(sender, args, true);
                case "bank" -> handleBank(sender, args);
                case "dropcash" -> handleDropCash(sender, args);
                case "paycash" -> handlePayCash(sender, args);
                case "quests" -> handleQuests(sender, args);
                case "achievements" -> handleAchievements(sender, args);
                case "passive" -> handlePassive(sender, args);
                case "spawn" -> handleSpawn(sender, args);
                case "rtp" -> handleRtp(sender, args);
                case "fly" -> handleFly(sender, args);
                // premium-only informational commands use read-only Bukkit player metadata. these commands read metadata only; I am not turning a simple lookup into a profile rummage.
                case "playtime" -> handlePlaytime(sender, args);
                case "seen" -> handleSeen(sender, args);
                case "warn" -> handleWarn(sender, args);
                case "warnings" -> handleWarnings(sender, args);
                case "clearwarnings" -> handleClearWarnings(sender, args);
                case "unwarn" -> handleUnwarn(sender, args);
                case "freeze" -> handleFreeze(sender, args, true);
                case "unfreeze" -> handleFreeze(sender, args, false);
                case "clearchat" -> handleClearChat(sender, args);
                    case "azzamcore" -> handleCore(sender, args);
                case "mute" -> handleMute(sender, args);
                case "unmute" -> handleUnmute(sender, args);
                case "kick" -> handleKick(sender, args);
                case "tempban", "temp-ban" -> handleTempban(sender, args);
                case "ban" -> handleBan(sender, args);
                case "ban-ip" -> handleBanIp(sender, args);
                case "unban" -> handleUnban(sender, args);
                case "unban-ip" -> handleUnbanIp(sender, args);
                default -> sendCore(sender, "Unknown AzzamCore command.");
            }
        }

        @Override
        public Collection<String> suggest(CommandSourceStack source, String[] args) {
            // hide /azzamcore suggestions from players who cannot use the root command. Filtering is cosmetic; the server-side execution gate remains the lock, and I keep both.
            if (label.equals("azzamcore") && !canUse(source.getSender())) return List.of();
            return complete(source.getSender(), label, args);
        }
    }

    private void handleGems(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) { sendDomain(sender, "economy", "Only players can open the Gems menu."); return; }
        if (args.length == 0) {
            economyMenus.openOverview(player);
            return;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("balance")) {
            try {
                // expose a read-only personal balance using PlayerPoints API rather than its disabled command surface.
                sendDomain(sender, "economy", "Your balance: " + economyMenus.balance(player) + " Gems.");
            } catch (ReflectiveOperationException | RuntimeException error) {
                sendDomain(sender, "economy", "Your Gems balance could not be read. Please contact staff.");
                getLogger().warning("Could not read Gems balance: " + error.getMessage());
            }
            return;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("exchange")) {
            economyMenus.openExchange(player);
            return;
        }
        if (args.length == 1 && (args[0].equalsIgnoreCase("ranks") || args[0].equalsIgnoreCase("rankshop"))) {
            economyMenus.openRankShop(player);
            return;
        }
        // the /gems shop opens the additive category store; exchange and ranks remain unchanged. the store gets its own entry without hijacking rank or exchange; I am keeping purchase flows in separate lanes.
        if (args.length == 1 && args[0].equalsIgnoreCase("shop")) {
            if (gemsShop == null) sendDomain(sender, "economy", "The Gems Store is unavailable right now.");
            else gemsShop.openCategories(player);
            return;
        }
        sendDomain(sender, "economy", "Usage: /gems [balance|exchange|ranks|shop]");
    }

    // let players open the same Gems rank-shop offer menu directly without entering the main Gems overview first. bypassing a menu is fine; bypassing the debit/permission checks would be free ranks with extra steps.
    private void handleRankShop(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) { sendDomain(sender, "ranks", "Only players can open the rank shop."); return; }
        if (args.length != 0) { sendDomain(sender, "ranks", "Usage: /rankshop"); return; }
        economyMenus.openRankShop(player);
    }

    // delegate /vault to the persistent premium vault menu; no player data is stored in Essentials userdata. the vault ledger owns these records; stuffing them into Essentials userdata would be a gross little data-lifecycle mess.
    private void handleVault(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) { sendDomain(sender, "ranks", "Personal vaults are available in-game only."); return; }
        if (args.length != 0) { sendDomain(sender, "ranks", "Usage: /vault"); return; }
        if (vaultMenus == null) { sendDomain(sender, "ranks", "The vault service is unavailable. Contact staff."); return; }
        vaultMenus.open(player);
    }

    private void handleExchange(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) { sendDomain(sender, "economy", "Only players can exchange Rupiah for Gems."); return; }
        if (args.length == 0) {
            economyMenus.openExchange(player);
            return;
        }
        if (args.length != 1) { sendDomain(sender, "economy", "Usage: /exchangegems [gems]"); return; }
        try {
            int amount = Integer.parseInt(args[0]);
            var result = exchanges.exchange(player, amount);
            sendDomain(sender, "economy", result.message());
            if (result.transactionId() != null) sendDomain(sender, "economy", "Transaction: " + result.transactionId());
            debug("exchange-player=" + player.getUniqueId() + " gems=" + amount + " success=" + result.success());
        } catch (NumberFormatException error) {
            // send one validation error for a rejected amount. I would rather give one useful answer than make the player read a chorus of near-identical complaints.
            sendDomain(sender, "economy", "Enter a whole-number Gem amount.");
        }
    }

    private void handleRedeem(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) { sendDomain(sender, "voucher", "Only players can redeem vouchers."); return; }
        if (args.length != 1) { sendDomain(sender, "voucher", "Usage: /redeem <code>"); return; }
        // rank vouchers may complete through LuckPerms asynchronously; reply on the server thread after the claim is finalized. LuckPerms can finish off-thread, so I marshal the response back before touching chat; Bukkit is not thread-safe just because the callback looks friendly.
        vouchers.redeem(player, args[0]).whenComplete((result, error) -> Bukkit.getScheduler().runTask(this, () -> {
            if (error != null) {
                getLogger().severe("Voucher redemption failed: " + error.getMessage());
                sendDomain(sender, "voucher", "Voucher redemption failed. Check the server log.");
            } else sendDomain(sender, "voucher", result.message());
        }));
    }

    private void handleReward(CommandSender sender, String[] args, boolean weekly) {
        if (!(sender instanceof Player player)) { sendDomain(sender, "rewards", "Only players can claim personal rewards."); return; }
        String kind = weekly ? "weekly" : "daily";
        if (args.length > 1 || (args.length == 1 && !Set.of("claim", "info").contains(args[0].toLowerCase(Locale.ROOT)))) {
            sendDomain(sender, "rewards", "Usage: /" + kind + " [claim|info]"); return;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("info")) {
            sendDomain(sender, "rewards", claimRewards.status(player, weekly));
            return;
        }
        var result = claimRewards.claim(player, weekly);
        sendDomain(sender, "rewards", result.message());
    }

    // /bank exposes a GUI plus direct deposit/withdraw convenience subcommands; the bank balance is not Vault cash. The callback may arrive after the initiating state changed, so the completion path checks the saved result before announcing success.
    private void handleBank(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) { sendDomain(sender, "economy", "The bank is available in-game only."); return; }
        // an unopened account displays the Banker creation flow, never deposit or withdrawal controls. no account, no money buttons; the menu does not get to cosplay as a bank before the ledger exists.
        if (!bankService.hasAccount(player.getUniqueId())) {
            if (bankNpcs != null) bankNpcs.openBankDialogue(player);
            else MiniMessageText.send(player, "<red>Bank account creation is temporarily unavailable. Please contact staff.");
            return;
        }
        if (args.length == 0) { bankMenus.open(player); return; }
        try {
            if (args.length == 1 && args[0].equalsIgnoreCase("balance")) {
                sendDomain(sender, "economy", "Cash: " + RupiahFormatter.format((long) economy.balance(player))
                        + " | Bank: " + RupiahFormatter.format((long) bankService.balance(player.getUniqueId())));
                return;
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("deposit")) {
                long amount = Long.parseLong(args[1]);
                sendDomain(sender, "economy", bankMenus.deposit(player, amount) ? "Deposit completed." : "Deposit failed; check your cash balance.");
                return;
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("withdraw")) {
                long amount = Long.parseLong(args[1]);
                sendDomain(sender, "economy", bankMenus.withdraw(player, amount) ? "Withdrawal completed." : "Withdrawal failed; check your bank balance and cash capacity.");
                return;
            }
            if (args.length == 3 && args[0].equalsIgnoreCase("transfer")) {
                Player target = Bukkit.getPlayerExact(args[1]);
                long amount = Long.parseLong(args[2]);
                if (target == null || !target.isOnline()) { sendDomain(sender, "economy", "The recipient must be online."); return; }
                if (amount < 1L || amount > VaultBridge.MAX_EXACT_INTEGER_AMOUNT) { sendDomain(sender, "economy", "Enter a positive whole Rupiah amount."); return; }
                if (!bankService.hasAccount(target.getUniqueId())) { sendDomain(sender, "economy", "That player has not opened a bank account."); return; }
                boolean moved = bankService.transfer(player.getUniqueId(), target.getUniqueId(), amount);
                sendDomain(sender, "economy", moved ? "Transferred " + RupiahFormatter.format(amount) + " to " + target.getName() + "'s bank account." : "Transfer failed. Check your balance and the target account.");
                if (moved) {
                    // completed bank transfers count toward both players' lifetime achievement ledgers. the provider gives me one reliable completion point, so I use it; this API is not pretty, but inventing a second completion signal would be worse.
                    if (achievements != null) {
                        achievements.increment(player.getUniqueId(), "banking.transfers", 1);
                        achievements.increment(player.getUniqueId(), "banking.transfer_volume", Math.max(1L, amount / 1000L));
                        achievements.increment(target.getUniqueId(), "banking.transfers", 1);
                    }
                    sendDomain(target, "economy", player.getName() + " transferred " + RupiahFormatter.format(amount) + " to your bank account.");
                }
                return;
            }
        } catch (NumberFormatException error) {
            sendDomain(sender, "economy", "Enter a whole Rupiah amount."); return;
        } catch (ReflectiveOperationException error) {
            sendDomain(sender, "economy", "Your cash balance could not be read."); return;
        }
        sendDomain(sender, "economy", "Usage: /bank [balance|deposit <amount>|withdraw <amount>|transfer <player> <amount>]");
    }

    // /paycash is proximity- and daily-limited; recipient cash overflow is denied rather than redirected to bank. quietly depositing the excess would turn a cash-transfer rule into a bank exploit; I am not letting one command smuggle money around the cap.
    private void handlePayCash(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) { sendDomain(sender, "economy", "Only players can use /paycash."); return; }
        if (args.length != 2) { sendDomain(sender, "economy", "Usage: /paycash <player> <amount>"); return; }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null || !target.isOnline()) { sendDomain(sender, "economy", "That player is not online."); return; }
        if (target.equals(player)) { sendDomain(sender, "economy", "You cannot pay yourself."); return; }
        // outstanding combat-log cash debt must be settled before a player can send cash to someone else. combat debt is settled first; I refuse to build a transfer path that rewards ducking the bill.
        if (bankService.debtBalance(player.getUniqueId()) > 0.0) { sendDomain(sender, "economy", "You must repay your outstanding cash debt before using /paycash."); return; }
        if (!target.getWorld().equals(player.getWorld()) || target.getLocation().distanceSquared(player.getLocation())
                > Math.pow(getConfig().getDouble("bank.transfer-range-blocks", 8.0), 2)) {
            sendDomain(sender, "economy", "You must be within " + getConfig().getDouble("bank.transfer-range-blocks", 8.0) + " blocks of that player."); return;
        }
        final long amount;
        try { amount = Long.parseLong(args[1]); }
        catch (NumberFormatException error) { sendDomain(sender, "economy", "Enter a whole Rupiah amount."); return; }
        long minimumTransfer = Math.max(1L, getConfig().getLong("bank.minimum-player-transfer", 100L));
        long perTransfer = getConfig().getLong("bank.maximum-player-transfer", 25_000L);
        long dailyLimit = getConfig().getLong("bank.daily-player-transfer-limit", 100_000L);
        // use one 100-Rupiah default for both validation and the displayed /paycash minimum. I keep the rule and its explanation tied to one value; split defaults are a support-ticket generator.
        if (amount < minimumTransfer || amount > perTransfer) {
            sendDomain(sender, "economy", "Each cash transfer must be between " + RupiahFormatter.format(minimumTransfer) + " and " + RupiahFormatter.format(perTransfer) + "."); return;
        }
        if (!bankService.canTransfer(player.getUniqueId(), amount, dailyLimit)) {
            sendDomain(sender, "economy", "You have reached your UTC daily /paycash limit."); return;
        }
        try {
            if (economy.balance(player) < amount) { sendDomain(sender, "economy", "You do not have enough spendable cash."); return; }
            if (economy.balance(target) + amount > cashCap) { sendDomain(sender, "economy", "That player's cash balance would exceed " + RupiahFormatter.format(cashCap) + ". Player transfers cannot overflow into bank."); return; }
            if (!economy.withdraw(player, amount)) { sendDomain(sender, "economy", "The cash withdrawal could not be confirmed."); return; }
            if (!economy.depositPlayerTransfer(target, amount)) {
                economy.depositBankWithdrawal(player, amount); // exact rollback must bypass the server-income reduction. a refund restores value already paid; taxing the undo would be a particularly ugly bit of accounting.
                sendDomain(sender, "economy", "The transfer was denied. The recipient may be at the cash limit."); return;
            }
            if (!bankService.recordTransfer(player.getUniqueId(), amount)) {
                economy.withdraw(target, amount);
                economy.depositBankWithdrawal(player, amount); // restore the sender’s exact cash amount on persistence rollback. the rollback returns the exact debit; I am not rounding someone’s money into a shrug.
                sendDomain(sender, "economy", "The transfer limit record failed; the transaction was rolled back."); return;
            }
            sendDomain(sender, "economy", "Sent " + RupiahFormatter.format(amount) + " cash to " + target.getName() + ".");
            sendDomain(target, "economy", "Received " + RupiahFormatter.format(amount) + " cash from " + player.getName() + ".");
        } catch (ReflectiveOperationException error) {
            getLogger().severe("/paycash transaction error: " + error.getMessage());
            sendDomain(sender, "economy", "The transfer could not be completed. Contact staff.");
        }
    }

    // keep achievement rewards opt-in; opening the menu never automatically claims completed tiers. I want the player to choose the claim, not have an inventory click make a financial decision for them.
    private void handleAchievements(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) { sendDomain(sender, "info", "Achievements are available in-game only."); return; }
        if (args.length != 0) { sendDomain(sender, "info", "Usage: /achievements"); return; }
        if (achievements == null) { sendDomain(sender, "info", "The achievement catalogue is unavailable. Contact staff."); return; }
        achievements.open(player);
    }

    private void handleQuests(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) { sendDomain(sender, "rewards", "Quest journals are available in-game only."); return; }
        if (args.length != 0) { sendDomain(sender, "rewards", "Usage: /quests"); return; }
        if (quests == null) { sendDomain(sender, "rewards", "The quest service is unavailable."); return; }
        quests.open(player);
    }

    // delegate /passive to the persistent PvP protection/combat state machine. the command is only the front door; I keep the actual state transitions in one service.
    private void handlePassive(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) { sendDomain(sender, "security", "Only players can toggle passive mode."); return; }
        if (args.length != 0) { sendDomain(sender, "security", "Usage: /passive"); return; }
        if (combat == null) { sendDomain(sender, "security", "Combat protection is unavailable."); return; }
        sendDomain(sender, "security", combat.togglePassive(player));
    }

    private void handleSpawn(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) { sendDomain(sender, "info", "Spawn teleport is available in-game only."); return; }
        if (args.length != 0) { sendDomain(sender, "info", "Usage: /spawn"); return; }
        sendDomain(sender, "info", travel.spawn(player) ? "Teleported to spawn." : "The configured spawn world is not loaded.");
    }

    private void handleRtp(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) { sendDomain(sender, "info", "Random teleport is available in-game only."); return; }
        if (args.length != 0) { sendDomain(sender, "info", "Usage: /rtp"); return; }
        sendDomain(sender, "info", travel.randomTeleport(player));
    }

    private void handleFly(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) { sendDomain(sender, "info", "Flight is available in-game only."); return; }
        // keep the existing no-argument toggle while exposing a MOD+-only speed subcommand without colliding with EssentialsX. I preserve the familiar toggle and keep the speed control behind its own permission; no command-name wrestling match needed.
        if (args.length == 0) {
            sendDomain(sender, "info", travel.toggleFly(player));
            return;
        }
        if (args[0].equalsIgnoreCase("speed") && args.length == 1) {
            sendDomain(sender, "info", travel.currentFlySpeed(player));
            return;
        }
        if (args[0].equalsIgnoreCase("speed") && args.length == 2) {
            sendDomain(sender, "info", travel.setFlySpeed(player, args[1]));
            return;
        }
        sendDomain(sender, "info", "Usage: /fly [speed <1-10|reset>]");
    }

    private void handlePlaytime(CommandSender sender, String[] args) {
        // playtime is intentionally public; it only reads the calling player's own statistic. charging a player to check their own hours would be a particularly embarrassing little racket.
        if (!(sender instanceof Player player)) {
            sendDomain(sender, "info", "This command is available to players only.");
            return;
        }
        if (args.length != 0) {
            sendDomain(sender, "info", "Usage: /playtime");
            return;
        }
        // bukkit's PLAY_ONE_MINUTE statistic is stored in ticks; format it without exposing another player's stats. the constant's name is a historical oddity; I convert the unit instead of repeating its lie in the output.
        long totalSeconds = Math.max(0L, player.getStatistic(Statistic.PLAY_ONE_MINUTE) / 20L);
        long days = totalSeconds / 86_400L;
        long hours = (totalSeconds % 86_400L) / 3_600L;
        long minutes = (totalSeconds % 3_600L) / 60L;
        sendDomain(sender, "info", "Your total playtime: " + days + "d " + hours + "h " + minutes + "m.");
    }

    // the MVP and higher can check a player's last login without exposing private IP or authentication information. I keep the response to presence history; account secrets are not a side dish.
    private void handleSeen(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) { sendDomain(sender, "info", "This command is available to players only."); return; }
        if (args.length != 1) { sendDomain(sender, "info", "Usage: /seen <player>"); return; }
        OfflinePlayer target = Bukkit.getOfflinePlayer(args[0]);
        String targetName = target.getName() == null ? args[0] : target.getName();
        if (target.isOnline()) {
            sendDomain(sender, "info", targetName + " is currently online.");
            return;
        }
        if (!target.hasPlayedBefore() || target.getLastPlayed() <= 0L) {
            sendDomain(sender, "info", "No previous session was found for " + targetName + ".");
            return;
        }
        Instant lastSeen = Instant.ofEpochMilli(target.getLastPlayed());
        String formatted = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'").withZone(ZoneOffset.UTC).format(lastSeen);
        sendDomain(sender, "info", targetName + " was last online at " + formatted + ".");
    }

    private void handleWarn(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.warn")) { sendCore(sender, "You do not have permission to warn players."); return; }
        if (rankMuteService == null || args.length < 2) { sendCore(sender, "Usage: /warn <player> <reason>"); return; }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) { sendCore(sender, "The target must be online so rank protection can be checked."); return; }
        if (sender instanceof Player actor && !rankMuteService.canModerate(actor, target)) {
            sendCore(sender, "You may only warn lower-ranked players; bypass ranks are protected."); return;
        }
        String reason = cleanReason(String.join(" ", Arrays.copyOfRange(args, 1, args.length)));
        try {
            int count = moderationRecords.add(target.getUniqueId(), target.getName(), sender.getName(), reason);
            sendCore(sender, "Warned " + target.getName() + ". Total warnings: " + count + ".");
            sendDomain(target, "security", "You received a staff warning: " + reason);
            broadcastModeration(sender.getName(), "warned", target.getName(), null);
            auditModeration("WARN", sender, target.getName(), reason);
        } catch (IOException error) {
            sendCore(sender, "The warning could not be saved: " + error.getMessage());
        }
    }

    private void handleUnwarn(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.unwarn")) { sendCore(sender, "You do not have permission to remove warnings."); return; }
        if (args.length != 1) { sendCore(sender, "Usage: /unwarn <player>"); return; }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) { sendCore(sender, "The target must be online so rank protection can be checked."); return; }
        if (sender instanceof Player actor && (rankMuteService == null || !rankMuteService.canModerate(actor, target))) {
            sendCore(sender, "You may only remove warnings from lower-ranked players."); return;
        }
        try {
            boolean removed = moderationRecords.removeLatest(target.getUniqueId());
            if (!removed) { sendCore(sender, target.getName() + " has no warnings to remove."); return; }
            sendCore(sender, "Removed the most recent warning for " + target.getName() + ".");
            sendDomain(target, "security", "A staff warning on your record has been removed.");
            auditModeration("UNWARN", sender, target.getName(), "latest warning removed");
        } catch (IOException error) {
            sendCore(sender, "The warning could not be removed: " + error.getMessage());
        }
    }

    private void handleWarnings(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.warnings")) { sendCore(sender, "You do not have permission to inspect warnings."); return; }
        if (args.length != 1) { sendCore(sender, "Usage: /warnings <player>"); return; }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) { sendCore(sender, "The target must be online."); return; }
        if (sender instanceof Player actor && rankMuteService != null && !rankMuteService.canModerate(actor, target)) {
            sendCore(sender, "You may only inspect lower-ranked players."); return;
        }
        List<String> warnings = moderationRecords.list(target.getUniqueId());
        sendCore(sender, target.getName() + " has " + warnings.size() + " warning(s).");
        warnings.forEach(line -> sendCore(sender, line));
    }

    private void handleClearWarnings(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.clearwarnings")) { sendCore(sender, "You do not have permission to clear warnings."); return; }
        if (args.length != 1) { sendCore(sender, "Usage: /clearwarnings <player>"); return; }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) { sendCore(sender, "The target must be online."); return; }
        if (sender instanceof Player actor && rankMuteService != null && !rankMuteService.canModerate(actor, target)) {
            sendCore(sender, "You may only clear warnings for lower-ranked players."); return;
        }
        try {
            int count = moderationRecords.clear(target.getUniqueId());
            sendCore(sender, "Cleared " + count + " warning(s) for " + target.getName() + ".");
            auditModeration("CLEAR_WARNINGS", sender, target.getName(), "count=" + count);
        } catch (IOException error) {
            sendCore(sender, "Warnings could not be cleared: " + error.getMessage());
        }
    }

    private void handleFreeze(CommandSender sender, String[] args, boolean freeze) {
        if (!hasAccess(sender, "azzamcore.freeze")) { sendCore(sender, "You do not have permission to freeze players."); return; }
        if (args.length != 1) { sendCore(sender, "Usage: /" + (freeze ? "freeze" : "unfreeze") + " <player>"); return; }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) { sendCore(sender, "The target must be online."); return; }
        // both freeze and unfreeze obey the same strict lower-rank target protection. I apply the same rank boundary in both directions; staff should not need to guess which half is safer.
        if (sender instanceof Player actor && (rankMuteService == null || !rankMuteService.canModerate(actor, target))) {
            sendCore(sender, "You may only manage lower-ranked players; equal/higher and bypass ranks are protected."); return;
        }
        if (freeze) frozenPlayers.add(target.getUniqueId()); else frozenPlayers.remove(target.getUniqueId());
        String action = freeze ? "froze" : "unfroze";
        sendCore(sender, "You " + action + " " + target.getName() + ".");
        sendDomain(target, "security", freeze ? "<red>You have been frozen by staff." : "<green>You have been unfrozen.");
        broadcastModeration(sender.getName(), action, target.getName(), null);
        auditModeration(freeze ? "FREEZE" : "UNFREEZE", sender, target.getName(), "");
    }

    private void handleClearChat(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.clearchat")) { sendCore(sender, "You do not have permission to clear chat."); return; }
        if (args.length != 0) { sendCore(sender, "Usage: /clearchat"); return; }
        for (Player online : Bukkit.getOnlinePlayers()) {
            for (int line = 0; line < 100; line++) online.sendMessage(" ");
            sendDomain(online, "security", "Chat was cleared by " + sender.getName() + ".");
        }
        auditModeration("CLEAR_CHAT", sender, "all players", "");
    }

    @EventHandler
    public void onFrozenPlayerMove(PlayerMoveEvent event) {
        if (!frozenPlayers.contains(event.getPlayer().getUniqueId()) || event.getTo() == null) return;
        // frozen players may rotate their view, but cannot change block coordinates until staff unfreezes them. I leave camera movement alone; immobilizing the mouse would be both pointless and miserable.
        if (event.getFrom().getBlockX() != event.getTo().getBlockX()
                || event.getFrom().getBlockY() != event.getTo().getBlockY()
                || event.getFrom().getBlockZ() != event.getTo().getBlockZ()) {
            event.setTo(event.getFrom().clone().setDirection(event.getTo().getDirection()));
        }
    }

    private void handleCore(CommandSender sender, String[] args) {
        // do not rely on CommandWhitelist; reject unauthorized senders before showing usage or subcommands. I enforce the gate here because another plugin's whitelist is not my authorization system.
        if (!canUseCoreInvocation(sender, args)) {
            sendCore(sender, "You do not have permission to access that AzzamCore command.");
            return;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) { sendCoreHelp(sender); return; }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "rate" -> handleRate(sender, Arrays.copyOfRange(args, 1, args.length));
            case "shop-rate" -> handleShopRate(sender, Arrays.copyOfRange(args, 1, args.length));
            case "voucher" -> handleVoucher(sender, Arrays.copyOfRange(args, 1, args.length));
            case "transaction" -> handleTransaction(sender, Arrays.copyOfRange(args, 1, args.length));
            case "rank" -> handleRank(sender, Arrays.copyOfRange(args, 1, args.length));
            case "debug" -> handleDebug(sender, Arrays.copyOfRange(args, 1, args.length));
            case "quest" -> handleQuestAdmin(sender, Arrays.copyOfRange(args, 1, args.length));
            // nPC placement/removal is a DEV-only in-game world edit, so staff choose the exact spawn location. I use the caller's location as the placement reference; console has no feet to stand on.
            case "npc" -> handleNpcAdmin(sender, Arrays.copyOfRange(args, 1, args.length));
            // privileged bank administration uses the persistent bank ledger, not Vault economy shortcuts. admin edits still go through the bank ledger; routing them through Vault would be an accounting side door with a very ugly audit trail.
            case "bank" -> handleAdminBank(sender, Arrays.copyOfRange(args, 1, args.length));
            // the DEV controls the configurable automatic Danger Zone event without exposing its live coordinates. I keep the event controls available without turning the live center into public target practice.
            case "dangerzone" -> handleDangerZoneAdmin(sender, Arrays.copyOfRange(args, 1, args.length));
            // the MOD+ can use only this explicitly permitted subcommand; every other /azzamcore area stays DEV/OP/console-only. I keep the exemption scoped to one branch; a root-level yes would be a permission leak wearing a friendly face.
            case "troll" -> { if (mischiefProtocol != null) mischiefProtocol.execute(sender, Arrays.copyOfRange(args, 1, args.length)); }
            // reload reads the newest config.yml values without resetting player ledgers or rank/quest data. configuration reload is not a licence to wipe player history; I keep those jobs separate.
            case "reload" -> handleCoreReload(sender, Arrays.copyOfRange(args, 1, args.length));
            // dispatch the console-only routed payout commands instead of advertising them without an executable route. I keep the payout entry point tied to the actual console sender; command labels are not authority.
            case "kitpayout" -> handleKitPayout(sender, Arrays.copyOfRange(args, 1, args.length));
            case "eco-give" -> handleControlledEcoGive(sender, Arrays.copyOfRange(args, 1, args.length));
            // the CrazyCrates can award Gems through PlayerPoints' API without enabling the unsafe /points command. the server dispatcher stays the only entrance; letting this command loose would be a properly bad afternoon;
            case "crate-gems" -> handleCrateGems(sender, Arrays.copyOfRange(args, 1, args.length));
            default -> sendCoreHelp(sender);
        }
    }

    // allow only the CrazyCrates console reward dispatcher to credit Gems through the PlayerPoints API. the console dispatcher is the only trusted entrance; player aliases do not get a seat at this table;
    private void handleCrateGems(CommandSender sender, String[] args) {
        if (!isConsole(sender)) { sendCore(sender, "Crate Gems rewards can only be dispatched by the server console."); return; }
        if (args.length != 2 || points == null) { sendCore(sender, "Usage: /azzamcore crate-gems <player> <amount>"); return; }
        Player target = Bukkit.getPlayerExact(args[0]);
        int amount;
        try { amount = Integer.parseInt(args[1]); }
        catch (NumberFormatException invalid) { sendCore(sender, "Gem reward amount must be a whole number."); return; }
        if (target == null || amount < 1 || amount > 100000) { sendCore(sender, "Target must be online and amount must be from 1 to 100000 Gems."); return; }
        try {
            if (!points.give(target.getUniqueId(), amount)) { sendCore(sender, "PlayerPoints rejected the Gems reward."); return; }
            sendCore(sender, "Granted " + amount + " Gems to " + target.getName() + " through the AzzamCore reward bridge.");
        } catch (ReflectiveOperationException | RuntimeException error) {
            sendCore(sender, "Gems reward failed: " + error.getMessage());
        }
    }

    // /dropcash turns only spendable Vault cash into a persisted, one-use voucher; Bank funds are never silently debited. I keep the bank balance out of this conversion; hidden withdrawals are a nasty surprise.
    private void handleDropCash(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) { sendDomain(sender, "economy", "Only players can use /dropcash."); return; }
        if (args.length != 1) { sendDomain(sender, "economy", "Usage: /dropcash <cash-amount>"); return; }
        final long amount;
        try { amount = Long.parseLong(args[0]); }
        catch (NumberFormatException invalid) { sendDomain(sender, "economy", "Enter a positive whole Rupiah amount."); return; }
        if (amount < 1L || amount > VaultBridge.MAX_EXACT_INTEGER_AMOUNT) {
            sendDomain(sender, "economy", "The cash amount is outside the supported range.");
            return;
        }
        if (combat == null || !combat.dropCash(player, amount)) {
            sendDomain(sender, "economy", "Cash could not be dropped. Check your spendable cash balance and try again.");
        }
    }

    // /azzamcore bank is a separate DEV+ ledger-management surface and never touches Essentials/Vault cash. I keep this tool on the bank ledger; there is no back door to the player's wallet.
    private void handleAdminBank(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.bank.manage")) {
            sendCore(sender, "Missing permission: azzamcore.bank.manage.");
            return;
        }
        if (bankService == null) { sendCore(sender, "The bank ledger is unavailable."); return; }
        if (args.length == 0) {
            sendCore(sender, "Bank subcommands: balance, info, create, delete, set, add, remove, reset. Enter one to see its arguments.");
            return;
        }

        String action = args[0].toLowerCase(Locale.ROOT);
        if (!Set.of("balance", "info", "create", "delete", "set", "add", "remove", "reset").contains(action)) {
            sendCore(sender, "Unknown bank action. Use balance, info, create, delete, set, add, remove, or reset.");
            return;
        }
        if (args.length == 1) {
            // explain required bank arguments only after the requested action has been typed. I avoid dumping every possible syntax branch before the sender has picked a task.
            String usage = switch (action) {
                case "balance" -> "/azzamcore bank balance <player|*|**>";
                case "info", "create", "delete" -> "/azzamcore bank " + action + " <player>";
                case "set", "add", "remove" -> "/azzamcore bank " + action + " <player|*|**> <whole-rupiah-amount>";
                case "reset" -> "/azzamcore bank reset <player|*|**>";
                default -> "/azzamcore bank <subcommand>";
            };
            sendCore(sender, "Usage: " + usage);
            return;
        }
        String selector = args[1];
        if ((action.equals("balance") || action.equals("info") || action.equals("create") || action.equals("delete")) && args.length != 2) {
            sendCore(sender, "Usage: /azzamcore bank " + action + " <player|*|**> (single-player actions do not accept extra arguments).");
            return;
        }
        if ((action.equals("info") || action.equals("create") || action.equals("delete"))
                && (selector.equals("*") || selector.equals("**"))) {
            sendCore(sender, "This action requires one player name; wildcard targets are not accepted.");
            return;
        }

        List<OfflinePlayer> targets = resolveBankTargets(selector);
        if (targets.isEmpty()) {
            sendCore(sender, "No matching known player was found for '" + selector + "'. Use * for online players or ** for all known players.");
            return;
        }

        if (action.equals("balance")) {
            if (targets.size() == 1 && !selector.equals("*") && !selector.equals("**")) {
                OfflinePlayer target = targets.get(0);
                UUID id = target.getUniqueId();
                String name = safeOfflineName(target);
                sendCore(sender, name + " | Account: " + (bankService.hasAccount(id) ? "open" : "not open")
                        + " | Bank: " + RupiahFormatter.format((long) bankService.balance(id))
                        + " | Pending overflow: " + RupiahFormatter.format((long) bankService.pendingOverflow(id))
                        + " | Debt: " + RupiahFormatter.format((long) bankService.debtBalance(id)));
                return;
            }
            double total = 0.0;
            int accounts = 0;
            for (OfflinePlayer target : targets) {
                if (bankService.hasAccount(target.getUniqueId())) {
                    total += bankService.balance(target.getUniqueId());
                    accounts++;
                }
            }
            sendCore(sender, "Bank totals for " + targets.size() + " matched players: " + accounts + " open account(s), combined balance "
                    + RupiahFormatter.format((long) total) + ".");
            return;
        }

        if (action.equals("info")) {
            OfflinePlayer target = targets.get(0);
            UUID id = target.getUniqueId();
            sendCore(sender, safeOfflineName(target) + " | Account: " + (bankService.hasAccount(id) ? "open" : "not open")
                    + " | Balance: " + RupiahFormatter.format((long) bankService.balance(id))
                    + " | Pending overflow: " + RupiahFormatter.format((long) bankService.pendingOverflow(id))
                    + " | Combat debt: " + RupiahFormatter.format((long) bankService.debtBalance(id)));
            return;
        }

        if (action.equals("create") || action.equals("delete")) {
            OfflinePlayer target = targets.get(0);
            boolean changed = action.equals("create")
                    ? (!bankService.hasAccount(target.getUniqueId()) && bankService.createAccount(target.getUniqueId()))
                    : bankService.adminDeleteAccount(target.getUniqueId());
            sendCore(sender, changed
                    ? (action.equals("create") ? "Created bank account for " : "Deleted bank account for ") + safeOfflineName(target) + "."
                    : "No change was made; the account may already exist, be absent, or the ledger write may have failed.");
            return;
        }

        if (action.equals("set") || action.equals("add") || action.equals("remove")) {
            if (args.length != 3) {
                sendCore(sender, "Usage: /azzamcore bank " + action + " <player|*|**> <whole-rupiah-amount>");
                return;
            }
        } else if (args.length != 2) {
            sendCore(sender, "Usage: /azzamcore bank " + action + " <player|*|**>");
            return;
        }

        long amount = 0L;
        if (action.equals("set") || action.equals("add") || action.equals("remove")) {
            try { amount = Long.parseLong(args[2]); }
            catch (NumberFormatException invalid) { sendCore(sender, "Enter a whole Rupiah amount."); return; }
            if (amount < 0L || amount > VaultBridge.MAX_EXACT_INTEGER_AMOUNT || (action.equals("add") || action.equals("remove")) && amount == 0L) {
                sendCore(sender, "The amount is outside the supported range for this action.");
                return;
            }
        }

        int successes = 0;
        int failures = 0;
        for (OfflinePlayer target : targets) {
            UUID id = target.getUniqueId();
            boolean changed = switch (action) {
                case "set" -> bankService.adminSetBalance(id, amount);
                case "add" -> bankService.adminAddBalance(id, amount);
                case "remove" -> bankService.adminRemoveBalance(id, amount);
                case "reset" -> bankService.adminResetBalance(id);
                default -> false;
            };
            if (changed) successes++; else failures++;
        }
        sendCore(sender, "Bank " + action + " completed: " + successes + " succeeded, " + failures + " unchanged/failed across " + targets.size() + " player(s)." );
    }

    // * resolves online players; ** resolves every known offline profile plus online players without duplicate UUIDs. this branch is not a performance trick; it exists to keep one plugin’s odd callback from contaminating another plugin’s state.
    private List<OfflinePlayer> resolveBankTargets(String selector) {
        Map<UUID, OfflinePlayer> unique = new LinkedHashMap<>();
        if (selector.equals("*")) {
            for (Player player : Bukkit.getOnlinePlayers()) unique.put(player.getUniqueId(), player);
        } else if (selector.equals("**")) {
            for (OfflinePlayer player : Bukkit.getOfflinePlayers()) {
                if (player.getName() != null || player.hasPlayedBefore() || player.isOnline()) unique.put(player.getUniqueId(), player);
            }
            for (Player player : Bukkit.getOnlinePlayers()) unique.put(player.getUniqueId(), player);
        } else {
            Player online = Bukkit.getPlayerExact(selector);
            OfflinePlayer player = online != null ? online : Bukkit.getOfflinePlayer(selector);
            if (online != null || player.getName() != null || player.hasPlayedBefore()) unique.put(player.getUniqueId(), player);
        }
        return unique.values().stream().sorted(Comparator.comparing(AzzamCorePlugin::safeOfflineName, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    // old offline profiles can have no display name; keep admin output useful without inventing a username. I show the stable identifier when the pretty name is missing; fabrication is not a fallback.
    private static String safeOfflineName(OfflinePlayer player) {
        return player.getName() == null || player.getName().isBlank() ? player.getUniqueId().toString() : player.getName();
    }

    // route premium-kit cash through Vault instead of EssentialsX's internal /eco give implementation, which can bypass the Vault income policy. I use the same money route as other rewards; a kit command should not become an economy loophole.
    private void handleKitPayout(CommandSender sender, String[] args) {
        if (!isConsole(sender)) { sendCore(sender, "Premium kit payouts can only be issued by the server console."); return; }
        if (args.length != 2) { sendCore(sender, "Usage: /azzamcore kitpayout <online-player> <vip|vipplus|mvp|mvpplus|elite|mythic>"); return; }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) { sendCore(sender, "The kit recipient must be online."); return; }
        String rank = args[1].toLowerCase(Locale.ROOT);
        if (!PREMIUM_RANKS.contains(rank)) { sendCore(sender, "Unknown premium kit payout rank."); return; }
        long gross = getConfig().getLong("premium-kits.cash-payouts." + rank, 0L);
        if (gross < 1L) { sendCore(sender, "No cash payout is configured for " + rank + "."); return; }
        try {
            // vaultCashRouter applies the global income multiplier and sends cash-cap overflow to the bank. this is the shared path; I am not adding a second formula just because the caller came from a kit.
            if (!economy.deposit(target, gross)) { sendCore(sender, "The premium kit payout could not be credited to " + target.getName() + "."); return; }
            sendDomain(target, "rewards", "Your premium kit cash reward was credited after the server income adjustment; any cash-cap overflow was routed to your bank.");
            sendCore(sender, "Issued the " + rank + " kit cash payout to " + target.getName() + " through the routed economy.");
        } catch (ReflectiveOperationException error) {
            sendCore(sender, "The premium kit payout failed: " + error.getMessage());
        }
    }

    // centralize administrator cash grants so the cash cap, income multiplier, and overflow-to-bank policy always apply. staff authority changes who may grant money, but I keep the accounting rules fixed.
    private void handleControlledEcoGive(CommandSender sender, String[] args) {
        if (!isConsole(sender)) { sendCore(sender, "Use the server console for controlled economy grants."); return; }
        if (args.length != 2) { sendCore(sender, "Usage: /azzamcore eco-give <player> <gross-amount>"); return; }
        final long amount;
        try { amount = Long.parseLong(args[1]); }
        catch (NumberFormatException invalid) { sendCore(sender, "Enter a positive whole Rupiah amount."); return; }
        if (amount < 1L || amount > VaultBridge.MAX_EXACT_INTEGER_AMOUNT) { sendCore(sender, "The grant amount is outside the supported range."); return; }
        OfflinePlayer target = Bukkit.getOfflinePlayer(args[0]);
        try {
            // manual grants now use exactly the same Vault router as quests, Jobs, and premium kit payouts. A staff grant is still money movement; I am not giving it a private accounting universe.
            if (!economy.deposit(target, amount)) { sendCore(sender, "The economy grant could not be completed."); return; }
            sendCore(sender, "Granted " + RupiahFormatter.format(amount) + " gross to " + target.getName() + "; the configured income adjustment and cash/bank cap were applied.");
        } catch (ReflectiveOperationException error) {
            sendCore(sender, "The economy grant failed: " + error.getMessage());
        }
    }

    // block every player-issued EssentialsX /eco operation so no set/reset/give alias bypasses the cash ledger. I block the whole player surface, not just the one syntax somebody happened to remember.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerEcoGive(PlayerCommandPreprocessEvent event) {
        String[] tokens = parseEcoCommand(event.getMessage());
        if (tokens == null) return;
        event.setCancelled(true);
        sendDomain(event.getPlayer(), "security", "Direct EssentialsX economy commands are disabled. Player cash is managed by /bank and /paycash.");
    }

    // only console /eco give is accepted, and it is rerouted through the income multiplier, cash cap, and bank overflow policy. I check the actual sender and use the ordinary income pipeline; neither half gets a shortcut.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onConsoleEcoGive(ServerCommandEvent event) {
        String[] tokens = parseEcoCommand(event.getCommand());
        if (tokens == null) return;
        event.setCancelled(true);
        if (tokens.length != 4 || !tokens[1].equalsIgnoreCase("give")) {
            sendCore(event.getSender(), "Direct /eco commands are disabled; use /azzamcore eco-give <player> <gross-amount> for controlled grants.");
            return;
        }
        handleControlledEcoGive(event.getSender(), new String[]{tokens[2], tokens[3]});
    }

    // normalize namespaced and ordinary EssentialsX economy command roots before applying the same deny/reroute policy. I normalize first so a namespace prefix cannot act as a cheap disguise.
    private String[] parseEcoCommand(String command) {
        if (command == null) return null;
        String normalized = command.startsWith("/") ? command.substring(1) : command;
        String[] tokens = normalized.trim().split("\\s+");
        if (tokens.length == 0 || tokens[0].isBlank()) return null;
        String root = tokens[0].toLowerCase(Locale.ROOT);
        int separator = root.lastIndexOf(':');
        if (separator >= 0) root = root.substring(separator + 1);
        return root.equals("eco") ? tokens : null;
    }

    // staff can place the built-in guide NPC at their current location; no external Citizens dependency is required. I keep this adapter self-contained rather than adding another plugin to the startup parade.
    private void handleQuestAdmin(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.quest.manage")) { sendCore(sender, "Missing quest-management permission."); return; }
        if (args.length == 3 && args[0].equalsIgnoreCase("npc") && args[1].equalsIgnoreCase("set")
                && sender instanceof Player player && quests != null) {
            if (quests.placeNpc(player, args[2])) return;
        }
        sendCore(sender, "Usage: /azzamcore quest npc set <town-steward|prospector|guard> (run in-game at the NPC location).");
    }

    // staff manage NPCs by their public references while old questline IDs remain readable. I keep legacy IDs until saved entities have migrated; deleting them early is archaeology with a shovel.
    private void handleNpcAdmin(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.npc.manage")) { sendCore(sender, "You do not have permission to manage AzzamCore NPCs."); return; }
        Set<String> references = Set.of("banker", "town-steward", "prospector", "guard");
        if (args.length == 2 && args[0].equalsIgnoreCase("remove")) {
            String kind = args[1].toLowerCase(Locale.ROOT);
            if (!references.contains(kind) && !kind.equals("all")) {
                sendCore(sender, "Usage: /azzamcore npc remove <banker|town-steward|prospector|guard|all>.");
                return;
            }
            int removed = 0;
            if (kind.equals("banker") || kind.equals("all")) {
                int bankRemoved = bankNpcs == null ? 0 : bankNpcs.removeAll();
                if (bankRemoved < 0) { sendCore(sender, "Banker removal was cancelled because npc.yml could not be updated."); return; }
                removed += bankRemoved;
            }
            if (!kind.equals("banker") && quests != null) {
                // global removal continues to target only tagged AzzamCore quest NPCs, including legacy-tagged ones. I do not sweep ordinary villagers into the cleanup merely because they share a profession.
                int count = quests.removeNpc(kind);
                if (count < 0) { sendCore(sender, "Quest NPC removal was cancelled because npc.yml could not be updated or the reference was invalid."); return; }
                removed += count;
            }
            sendCore(sender, "Removed " + removed + " tagged AzzamCore NPC(s) from all loaded worlds.");
            return;
        }
        if (args.length >= 2 && args[0].equalsIgnoreCase("spawn") && sender instanceof Player player) {
            String kind = args[1].toLowerCase(Locale.ROOT);
            if (kind.equals("banker")) {
                String name = args.length > 2 ? String.join(" ", Arrays.copyOfRange(args, 2, args.length)) : null;
                if (bankNpcs == null) sendCore(sender, "The Banker NPC service is unavailable; check the AzzamCore startup log.");
                else bankNpcs.spawn(player, name);
                // the NPC service already sends a specific failure reason; do not append a misleading generic usage error. I let the useful error stand; stacking a generic warning on top only adds noise.
                return;
            }
            if (references.contains(kind)) {
                if (quests == null) sendCore(sender, "The quest NPC service is unavailable; check the AzzamCore startup log.");
                else quests.placeNpc(player, kind);
                // retain the placement service's safe-location, storage, and spawn-cleanup diagnostics on failure. I preserve the original failure context instead of replacing it with a cheerful but useless sentence.
                return;
            }
        }
        sendCore(sender, "Usage: /azzamcore npc spawn banker [display name] | /azzamcore npc spawn town-steward|prospector|guard | /azzamcore npc remove <banker|town-steward|prospector|guard|all>.");
    }

    // keep the existing Danger Zone controls and add a private coordinate preview with a clickable center-teleport action. Preview data is not teleport authority; the actual click performs a fresh server-side lookup.
    private void handleDangerZoneAdmin(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.dangerzone.manage")) { sendCore(sender, "You do not have permission to manage Danger Zones."); return; }
        if (combat == null) { sendCore(sender, "Combat service is unavailable."); return; }
        if (args.length == 1 && args[0].equalsIgnoreCase("status")) { sendCore(sender, combat.dangerZoneStatus()); return; }
        if (args.length == 1 && args[0].equalsIgnoreCase("start")) {
            sendCore(sender, combat.startDangerZone(true) ? "Danger Zone started." : "No valid Danger Zone location could be selected."); return;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("stop")) { combat.stopDangerZone(true); sendCore(sender, "Danger Zone stopped."); return; }
        if (args.length == 1 && args[0].equalsIgnoreCase("teleport")) {
            CombatService.DangerZoneBounds bounds = combat.dangerZoneBounds();
            if (bounds == null) { sendCore(sender, "There is no active Danger Zone available to inspect or teleport to."); return; }
            sendCore(sender, "Active Danger Zone in world: " + bounds.worldName() + " (horizontal X/Z bounds; all Y levels).");
            sendCore(sender, "Corner 1: X=" + String.format(Locale.ROOT, "%.1f", bounds.minX())
                    + ", Z=" + String.format(Locale.ROOT, "%.1f", bounds.minZ()) + ".");
            sendCore(sender, "Corner 2: X=" + String.format(Locale.ROOT, "%.1f", bounds.maxX())
                    + ", Z=" + String.format(Locale.ROOT, "%.1f", bounds.maxZ()) + ".");
            if (sender instanceof Player) {
                // use a real run-command click event so the player can confirm the teleport without typing another command. I let the server execute the command after click; client-side suggestion text is not a teleport.
                String prefix = getConfig().getString("messages.core-prefix", "<white>[<white>AzzamCore<white>] <reset>");
                Component button = Component.text("[ TELEPORT TO CENTER ]", NamedTextColor.GREEN, TextDecoration.BOLD)
                        .clickEvent(ClickEvent.runCommand("/azzamcore dangerzone teleport confirm"))
                        .hoverEvent(HoverEvent.showText(Component.text("Click to teleport to the center of this active Danger Zone.", NamedTextColor.YELLOW)));
                sender.sendMessage(parseConfiguredMessage(prefix).append(button));
            } else sendCore(sender, "Run this subcommand in-game to receive the clickable teleport button.");
            return;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("teleport") && args[1].equalsIgnoreCase("confirm")) {
            if (!(sender instanceof Player player)) { sendCore(sender, "Only an in-game player can use the Danger Zone teleport button."); return; }
            // resolve the active center again at click time, so a stale chat button cannot teleport into a stopped/replaced zone. A chat button has an expiry date in spirit even when the client forgets to delete it.
            if (!combat.teleportToDangerZoneCenter(player)) {
                sendCore(sender, "Teleport failed or was cancelled. Check that the Danger Zone is still active and no other server rule blocked the move.");
                return;
            }
            sendCore(sender, "Teleported to the center of the active Danger Zone.");
            return;
        }
        sendCore(sender, "Usage: /azzamcore dangerzone <status|start|stop|teleport>. Schedule/size/world values are configurable in config.yml.");
    }

    // reload AzzamCore's latest settings without discarding balances, cooldowns, combat notes, quest progress, or vouchers. I reload configuration only; player history is not a disposable cache.
    private void handleCoreReload(CommandSender sender, String[] args) {
        if (args.length != 0) { sendCore(sender, "Usage: /azzamcore reload"); return; }
        reloadConfig();
        sendCore(sender, "AzzamCore configuration reloaded. Persistent player data was preserved.");
        if (combat != null) combat.reloadSettings();
        if (shopBuyPriceFiles != null && shopBuyRates != null) Bukkit.getScheduler().runTask(this, this::applyCurrentShopBuyRate);
        // a previously unavailable optional EconomyShopGUI integration can be registered on the next config reload. I do not force the optional API at startup just to make the log look busy.
        if (shopPurchaseTax == null) shopPurchaseTax = new ShopPurchaseTaxListener(this);
        if (getConfig().getBoolean("taxes.shop-purchases.enabled", true) && !shopPurchaseTax.register()) {
            sendCore(sender, "PPN is enabled, but EconomyShopGUI's purchase hook is still unavailable. Check that EconomyShopGUI is installed and enabled.");
        }
    }

    private void handleRate(CommandSender sender, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("reset")) {
            // reset is a server-console-only operation and restores the saved automatic value for today's UTC date. I restore the recorded baseline; drawing a fresh random number would be a different operation.
            if (!isConsole(sender)) { sendCore(sender, "Only the server console can reset the Gems rate."); return; }
            try {
                if (!rates.resetManualRate()) sendCore(sender, "Today's Gems rate is not manually overridden, or its automatic baseline is unavailable.");
                else sendCore(sender, "Restored today's automatic UTC Gems rate: " + RupiahFormatter.format(rates.currentRate()) + " per Gem.");
            } catch (IOException error) { sendCore(sender, "The automatic Gems rate could not be restored: " + error.getMessage()); }
            return;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("show")) {
            try {
                rates.rollIfUtcDayChanged();
                sendCore(sender, "UTC date/time: " + UTC_DISPLAY.format(Instant.now()));
                // administrative rate inspection uses the same Rp 123.456,00 format as players see. Staff should not need to translate a second number format before answering a player.
                sendCore(sender, "Exchange rate: " + RupiahFormatter.format(rates.currentRate()) + " per Gem.");
            } catch (IOException error) {
                sendCore(sender, "The current UTC rate could not be verified. Contact staff.");
                getLogger().severe("Could not refresh UTC rate: " + error.getMessage());
            }
            return;
        }
        if (!args[0].equalsIgnoreCase("set") || args.length != 2) {
            sendCore(sender, "Usage: /azzamcore rate [show|set <rupiah-per-gem>|reset (console only)]"); return;
        }
        if (!isConsole(sender)) {
            if (!hasAccess(sender, "azzamcore.rate.manage")) sendCore(sender, "You do not have permission to manage the exchange rate.");
            else sendCore(sender, "Rate changes are console-only. Your in-game command cannot change today's rate.");
            return;
        }
        try {
            long value = Long.parseLong(args[1]);
            if (!rates.setManualRate(value)) { sendCore(sender, "The rate must be a positive whole Rupiah amount."); return; }
            // manual rate confirmation prints grouped Rupiah with two decimal places. display precision is part of the contract; the owner should not have to reverse-engineer a number that was already saved correctly.
            sendCore(sender, "Today's UTC exchange rate is now " + RupiahFormatter.format(value) + " per Gem.");
            debug("manual-rate-set=" + value + " utc=" + UTC_DISPLAY.format(Instant.now()));
        } catch (NumberFormatException error) {
            sendCore(sender, "Enter a positive whole-number rate.");
        } catch (IOException error) {
            sendCore(sender, "The new rate could not be saved: " + error.getMessage());
        }
    }

    private void handleShopRate(CommandSender sender, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("reset")) {
            // only console can restore today's automatic buy/sell percentages from their persisted daily snapshot. a reset is an administrative write, not a convenience button for players experimenting with prices.
            if (!isConsole(sender)) { sendCore(sender, "Only the server console can reset shop rates."); return; }
            try {
                if (!shopBuyRates.resetManualPercent()) sendCore(sender, "Today's shop rate is not manually overridden, or its automatic baseline is unavailable.");
                else sendDomain(sender, "shop", "Restored today's automatic shop rates: buy "
                        + shopBuyRates.currentPercent().stripTrailingZeros().toPlainString() + "% and sell adjustment "
                        + shopBuyRates.currentSellAdjustmentPercent().stripTrailingZeros().toPlainString() + "%." );
            } catch (IOException error) { sendCore(sender, "The automatic shop rates could not be restored: " + error.getMessage()); }
            return;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("show")) {
            // keep /azzamcore shop-rate show focused on live percentages; omit the long formula/calculation display. operators asked for the current rate, not a lecture from the command line.
            BigDecimal buyRate = shopBuyRates.currentPercent();
            BigDecimal sellAdjustment = shopBuyRates.currentSellAdjustmentPercent();
            BigDecimal effectiveSellRate = shopBuyRates.effectiveSellPercent();
            sendDomain(sender, "shop", "Current EconomyShopGUI rates:");
            sendDomain(sender, "shop", "Buy prices: " + buyRate.stripTrailingZeros().toPlainString() + "% of base.");
            sendDomain(sender, "shop", "Sell prices: " + effectiveSellRate.stripTrailingZeros().toPlainString() + "% of base (daily adjustment " + sellAdjustment.stripTrailingZeros().toPlainString() + "%).");
            sendDomain(sender, "shop", "UTC date: " + shopBuyRates.currentUtcDate() + " | Source: " + shopBuyRates.source());
            return;
        }
        if (!args[0].equalsIgnoreCase("set") || args.length != 2) {
            sendCore(sender, "Usage: /azzamcore shop-rate [show|set <percent>|reset (console only)]"); return;
        }
        // the DEV may manually override the shop percentage with its explicit maintenance permission; normal Members/Admins cannot. the permission is intentionally narrow; a rank label by itself is not a shop-rate override.
        if (!hasAccess(sender, "azzamcore.shoprate.manage")) {
            sendCore(sender, "You do not have permission to manage shop pricing.");
            return;
        }
        try {
            if (!shopBuyRates.setManualPercent(args[1], isConsole(sender))) {
                if (isConsole(sender)) sendCore(sender, "Enter any non-negative finite percentage representable by the shop API.");
                else sendCore(sender, "Enter a percentage between " + getConfig().getString("shop-buy-rate.manual-min-percent", "90")
                        + " and " + getConfig().getString("shop-buy-rate.manual-max-percent", "110") + ".");
                return;
            }
            sendDomain(sender, "shop", "Today's UTC shop rates are now buy "
                    + shopBuyRates.currentPercent().stripTrailingZeros().toPlainString() + "% with independent sell adjustment "
                    + shopBuyRates.currentSellAdjustmentPercent().stripTrailingZeros().toPlainString() + "%." );
            debug("manual-shop-rate=" + shopBuyRates.currentPercent().toPlainString() + " utc=" + UTC_DISPLAY.format(Instant.now()));
        } catch (IOException error) {
            sendCore(sender, "The shop rate could not be saved: " + error.getMessage());
        }
    }

    private void handleVoucher(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.voucher.manage")) { sendCore(sender, "You do not have permission to manage vouchers."); return; }
        if (args.length < 1) { sendCore(sender, "Usage: /azzamcore voucher <give|issue|info|revoke|resolve> ..."); return; }
        String action = args[0].toLowerCase(Locale.ROOT);
        try {
            // /azzamcore voucher give creates the server-side voucher and delivers an enchanted physical paper item. the paper is the carrier, not the authority; I keep the redeemable code in the server-side record.
            if (action.equals("give")) {
                if (args.length != 4) {
                    sendCore(sender, "Usage: /azzamcore voucher give <player|*|**> <cash-voucher|gems-voucher|rank-voucher|crate-key-voucher|reward-voucher> <value>");
                    return;
                }
                List<OfflinePlayer> targets = resolveBankTargets(args[1]);
                if (targets.isEmpty()) { sendCore(sender, "No matching player profiles were found."); return; }
                String kind = args[2].toLowerCase(Locale.ROOT);
                String value = args[3];
                int delivered = 0;
                int failed = 0;
                for (OfflinePlayer target : targets) {
                    VoucherItemService.GiveResult result = voucherItems.give(target, kind, value, sender.getName());
                    if (result.success()) delivered++; else failed++;
                    if (targets.size() == 1) {
                        sendCore(sender, result.message());
                    }
                }
                if (targets.size() > 1) sendCore(sender, "Physical voucher delivery completed: " + delivered + " queued/delivered, " + failed + " failed across " + targets.size() + " profile(s).");
                return;
            }
            if (action.equals("issue")) {
                // issue the new catalog-bound voucher reward types without changing the legacy Rupiah/Gems/rank grammar. I leave the established command grammar alone; new reward types should not break old muscle memory.
                if (args.length >= 4 && args[1].equalsIgnoreCase("crate-key")) {
                    if (args.length > 5) { sendCore(sender, "Usage: /azzamcore voucher issue crate-key <key-id> <amount> [expiry]"); return; }
                    long amount = Long.parseLong(args[3]);
                    var result = vouchers.issueCrateKey(args[2], amount, args.length == 5 ? args[4] : defaultVoucherExpiry(), sender.getName());
                    sendCore(sender, result.message());
                    if (result.code() != null) sendCore(sender, "Voucher code: " + result.code());
                    return;
                }
                if (args.length >= 3 && args[1].equalsIgnoreCase("reward")) {
                    if (args.length > 4) { sendCore(sender, "Usage: /azzamcore voucher issue reward <reward-id> [expiry]"); return; }
                    var result = vouchers.issueReward(args[2], args.length == 4 ? args[3] : defaultVoucherExpiry(), sender.getName());
                    sendCore(sender, result.message());
                    if (result.code() != null) sendCore(sender, "Voucher code: " + result.code());
                    return;
                }
                if (args.length >= 3 && args[1].equalsIgnoreCase("rank")) {
                    // enforce the exact rank-voucher grammar so completion and execution agree. I keep the parser strict here; a late completion callback must not turn a partially typed command into a second claim.
                    if (args.length > 5) { sendCore(sender, "Usage: /azzamcore voucher issue rank <rank> [expiry] [force|downgrade]"); return; }
                    String rankId = args[2];
                    String defaultExpiry = defaultVoucherExpiry();
                    String expiry = defaultExpiry;
                    boolean force = false;
                    if (args.length >= 4) {
                        if (args[3].equalsIgnoreCase("force") || args[3].equalsIgnoreCase("downgrade")) force = true;
                        else expiry = args[3];
                    }
                    if (args.length == 5) {
                        if (!args[4].equalsIgnoreCase("force") && !args[4].equalsIgnoreCase("downgrade")) { sendCore(sender, "The final optional argument must be 'force' or 'downgrade'."); return; }
                        force = true;
                    }
                    // after /azzamcore voucher is stripped, the supported grammar has at most five remaining arguments. I keep the arity bounded so malformed input does not wander into an unexpected parser branch.
                    if (force && !isConsole(sender)) { sendCore(sender, "Only console may issue a forced rank voucher that can downgrade/override another rank."); return; }
                    // persist a canonical issuer marker so forced vouchers can only ever be redeemed when issued by the real server console. a display name that says Console is not authority; I trust the issuer marker written by the actual sender.
                    String issuer = isConsole(sender) ? "CONSOLE" : sender.getName();
                    var result = vouchers.issueRank(rankId, expiry, issuer, force);
                    sendCore(sender, result.message());
                    if (result.code() != null) sendCore(sender, "Voucher code: " + result.code());
                    return;
                }
                if (args.length < 3 || args.length > 4) {
                    sendCore(sender, "Usage: /azzamcore voucher issue <rupiah|gems> <amount> [expiry] | crate-key <key-id> <amount> [expiry] | reward <reward-id> [expiry]"); return;
                }
                long amount = Long.parseLong(args[2]);
                var result = vouchers.issue(args[1], amount, args.length == 4 ? args[3] : defaultVoucherExpiry(), sender.getName());
                sendCore(sender, result.message());
                if (result.code() != null) sendCore(sender, "Voucher code: " + result.code());
                return;
            }
            if (action.equals("info") && args.length == 2) {
                String info = vouchers.info(args[1]);
                sendCore(sender, info == null ? "Voucher not found." : info);
                return;
            }
            if (action.equals("revoke") && args.length == 2) {
                boolean revoked = vouchers.revoke(args[1], sender.getName());
                sendCore(sender, revoked ? "Voucher revoked." : "Voucher was not found or is no longer available to revoke.");
                return;
            }
            if (action.equals("resolve") && args.length == 3) {
                if (!isConsole(sender)) { sendCore(sender, "Interrupted voucher claims can only be reconciled from console."); return; }
                boolean resolved = vouchers.resolveClaim(args[1], args[2], sender.getName());
                sendCore(sender, resolved ? "Voucher claim reconciled." : "Voucher is not awaiting reconciliation or resolution is invalid.");
                return;
            }
        } catch (NumberFormatException error) {
            sendCore(sender, "Voucher amount must be a whole number."); return;
        } catch (IOException error) {
            sendCore(sender, "Voucher storage operation failed: " + error.getMessage()); return;
        }
        sendCore(sender, "Invalid voucher command. Use /azzamcore help for clickable examples.");
    }

    // root help displays only subcommand names; clicking a name still suggests its full route without exposing player/amount arguments. help should reveal the map without printing everybody else’s destination.
    private void sendCoreHelp(CommandSender sender) {
        sender.sendMessage(Component.text("✦ AZZAMCORE COMMAND CENTER", NamedTextColor.GOLD, TextDecoration.BOLD));
        sender.sendMessage(Component.text("Choose a subcommand. Its available actions and required arguments are shown after you enter it.", NamedTextColor.GRAY));
        addHelpLine(sender, "/azzamcore rank", "rank", "Options: list, benefits, audit.", true);
        addHelpLine(sender, "/azzamcore rate", "rate", "Options: show, set, reset.", true);
        if (hasAccess(sender, "azzamcore.shoprate.manage")) addHelpLine(sender, "/azzamcore shop-rate", "shop-rate", "Options: show, set, reset.", true);
        if (hasAccess(sender, "azzamcore.voucher.manage")) addHelpLine(sender, "/azzamcore voucher", "voucher", "Options: give, issue, info, revoke, resolve.", true);
        if (hasAccess(sender, "azzamcore.transaction.manage")) addHelpLine(sender, "/azzamcore transaction", "transaction", "Options: status, resolve.", true);
        if (hasAccess(sender, "azzamcore.bank.manage")) {
            // bank help names its action choices only; the selected action prints its target/amount syntax. the short menu stays readable; the detail belongs to the action that needs it.
            addHelpLine(sender, "/azzamcore bank", "bank", "Options: balance, info, create, delete, set, add, remove, reset.", true);
        }
        if (hasAccess(sender, "azzamcore.npc.manage")) addHelpLine(sender, "/azzamcore npc", "npc", "Options: spawn, remove.", true);
        if (hasAccess(sender, "azzamcore.quest.manage")) addHelpLine(sender, "/azzamcore quest", "quest", "Options: npc.", true);
        if (hasAccess(sender, "azzamcore.dangerzone.manage")) addHelpLine(sender, "/azzamcore dangerzone", "dangerzone", "Options: status, start, stop, teleport.", true);
        if (hasAccess(sender, "azzamcore.troll")) {
            addHelpLine(sender, "/azzamcore troll", "troll", "Actions: fakeop, fakejoin, fakeleave, fakedeath, fakecrash, fakeadvancement, fakechallenge, fakechat, fakewhisper, fakeactionbar, scare, lightning.", true);
        }
        if (hasAccess(sender, "azzamcore.debug")) addHelpLine(sender, "/azzamcore debug", "debug", "Options: status, on, off.", true);
        if (hasAccess(sender, "azzamcore.admin")) addHelpLine(sender, "/azzamcore reload", "reload", "Reload supported AzzamCore settings.", true);
        if (isConsole(sender)) {
            addHelpLine(sender, "/azzamcore eco-give", "eco-give", "Route a server income grant through the cash/bank rules.", true);
            addHelpLine(sender, "/azzamcore kitpayout", "kitpayout", "Issue a configured premium kit payout.", true);
        }
    }

    private void addHelpLine(CommandSender sender, String command, String label, String description, boolean clickable) {
        // show only the subcommand label; retain the full command as its click-to-suggest route. the backing name is historical cruft, so I am not exposing it as another public label.
        Component line = Component.text("  • ", NamedTextColor.DARK_GRAY)
                .append(Component.text(label, NamedTextColor.AQUA, TextDecoration.BOLD)
                        .clickEvent(ClickEvent.suggestCommand(command))
                        .hoverEvent(HoverEvent.showText(Component.text(description, NamedTextColor.YELLOW))))
                .append(Component.text("  " + description, NamedTextColor.GRAY));
        sender.sendMessage(line);
    }

    private String defaultVoucherExpiry() {
        String expiry = getConfig().getString("vouchers.default-expiry", "30d");
        return expiry == null || expiry.isBlank() ? "30d" : expiry;
    }

    private void handleTransaction(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.transaction.manage")) { sendCore(sender, "You do not have permission to inspect exchange transactions."); return; }
        if (args.length == 2 && args[0].equalsIgnoreCase("status")) {
            String status = exchanges.status(args[1]);
            sendCore(sender, status == null ? "Transaction not found." : status);
            return;
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("resolve")) {
            if (!isConsole(sender)) { sendCore(sender, "Interrupted transactions can only be reconciled from console."); return; }
            try {
                boolean resolved = exchanges.resolve(args[1], args[2]);
                sendCore(sender, resolved ? "Transaction reconciled." : "Transaction is not awaiting review or resolution failed.");
            } catch (Exception error) {
                sendCore(sender, "Transaction reconciliation failed: " + error.getMessage());
            }
            return;
        }
        sendCore(sender, "Usage: /azzamcore transaction status <id> | resolve <id> <delivered|refund|refunded>");
    }

    private void handleRank(CommandSender sender, String[] args) {
        if (rankCatalog == null) { sendCore(sender, "Rank registry unavailable. Check plugins/AzzamCore/rank-definitions.yml."); return; }
        if (args.length == 0 || args[0].equalsIgnoreCase("list")) {
            sendCore(sender, "AZZAM SERVER rank order (lowest to highest):");
            for (RankCatalog.RankDefinition rank : rankCatalog.ordered()) {
                sendCore(sender, rank.weight() + ". " + rank.displayName() + " [" + rank.id() + "] — " + rank.kind());
            }
            return;
        }
        if (args[0].equalsIgnoreCase("benefits")) {
            // validate a requested group before creating a singleton list, avoiding List.of(null) on mistyped rank IDs. List.of(null) is an exception with no useful career prospects.
            List<RankCatalog.RankDefinition> selected;
            if (args.length == 1) selected = rankCatalog.ordered();
            else {
                RankCatalog.RankDefinition requested = rankCatalog.get(args[1].toLowerCase(Locale.ROOT));
                if (requested == null) { sendCore(sender, "Unknown rank. Run /azzamcore rank list."); return; }
                selected = List.of(requested);
            }
            if (selected.isEmpty()) { sendCore(sender, "Unknown rank. Run /azzamcore rank list."); return; }
            for (RankCatalog.RankDefinition rank : selected) {
                sendCore(sender, rank.displayName() + " benefits:");
                rank.benefits().forEach(benefit -> sendCore(sender, "  - " + benefit));
            }
            return;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("audit")) {
            if (!hasAccess(sender, "azzamcore.rank.audit")) { sendCore(sender, "You do not have permission to audit ranks and plugin permissions."); return; }
            if (rankAuditor == null) { sendCore(sender, "LuckPerms API unavailable."); return; }
            var report = rankAuditor.audit();
            // build 11 audits every loaded plugin's registered permission nodes in addition to rank metadata. I want the audit to see the live registration, not only what a plugin claims in its descriptor.
            sendCore(sender, "Server audit checked " + report.checkedGroups() + "/" + rankCatalog.size() + " groups, "
                    + report.checkedPlugins() + " loaded plugins, " + report.registeredPermissions()
                    + " permission nodes (" + report.sensitivePermissions() + " sensitive).");
            report.details().forEach(detail -> sendCore(sender, "[FOUND] " + detail));
            if (report.successful()) sendCore(sender, "All rank metadata and registered plugin permission policies match the Build 11 registry.");
            else {
                sendCore(sender, "Found " + report.issues().size() + " issue(s):");
                report.issues().forEach(issue -> sendCore(sender, "[ISSUE] " + issue));
                sendCore(sender, "Read-only audit: fix LuckPerms manually, then audit again.");
            }
            return;
        }
        sendCore(sender, "Usage: /azzamcore rank <list|audit|benefits [group]>");
    }

    private void handleDebug(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.debug")) { sendCore(sender, "You do not have permission to change debug mode."); return; }
        if (args.length == 0 || args[0].equalsIgnoreCase("status")) {
            sendCore(sender, "AzzamCore debug is " + (getConfig().getBoolean("debug.enabled", false) ? "enabled" : "disabled") + ".");
            return;
        }
        if (args.length != 1 || !(args[0].equalsIgnoreCase("on") || args[0].equalsIgnoreCase("off"))) {
            sendCore(sender, "Usage: /azzamcore debug <on|off|status>"); return;
        }
        boolean enabled = args[0].equalsIgnoreCase("on");
        getConfig().set("debug.enabled", enabled);
        saveConfig();
        sendCore(sender, "AzzamCore debug " + (enabled ? "enabled" : "disabled") + ".");
        getLogger().info("Debug mode " + (enabled ? "enabled" : "disabled") + " by " + sender.getName()
                + " at " + UTC_DISPLAY.format(Instant.now()));
    }

    private void handleMute(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.mute")) { sendCore(sender, "You do not have permission to mute players."); return; }
        if (rankMuteService == null) { sendCore(sender, "LuckPerms is unavailable; moderation is disabled."); return; }
        if (args.length < 2) { sendCore(sender, "Usage: /mute <player> <duration> [reason]"); return; }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) { sendCore(sender, "The target must be online so rank protection can be checked."); return; }
        String reason = args.length > 2 ? String.join(" ", Arrays.copyOfRange(args, 2, args.length)) : "";
        rankMuteService.mute(sender, target, args[1], reason).whenComplete((result, error) -> {
            if (error != null) { getLogger().severe("Mute failed: " + error.getMessage()); sendCore(sender, "Mute failed. Check the server log."); }
            else sendCore(sender, result.message());
        });
    }

    private void handleUnmute(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.unmute")) { sendCore(sender, "You do not have permission to unmute players."); return; }
        if (rankMuteService == null) { sendCore(sender, "LuckPerms is unavailable; moderation is disabled."); return; }
        if (args.length < 1) { sendCore(sender, "Usage: /unmute <player> [reason]"); return; }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) { sendCore(sender, "The target must be online so rank protection can be checked."); return; }
        String reason = args.length > 1 ? String.join(" ", Arrays.copyOfRange(args, 1, args.length)) : "";
        rankMuteService.unmute(sender, target, reason).whenComplete((result, error) -> {
            if (error != null) { getLogger().severe("Unmute failed: " + error.getMessage()); sendCore(sender, "Unmute failed. Check the server log."); }
            else sendCore(sender, result.message());
        });
    }

    private void handleKick(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.kick")) { sendCore(sender, "You do not have permission to kick players."); return; }
        if (rankMuteService == null) { sendCore(sender, "LuckPerms is unavailable; moderation is disabled."); return; }
        if (args.length < 1) { sendCore(sender, "Usage: /kick <player> [reason]"); return; }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) { sendCore(sender, "The target must be online so rank protection can be checked."); return; }
        if (sender instanceof Player actor && !rankMuteService.canModerate(actor, target)) {
            sendCore(sender, "You may only kick lower-ranked players; Owner/Co-Owner bypass ranks are protected."); return;
        }
        String reason = args.length > 1 ? cleanReason(String.join(" ", Arrays.copyOfRange(args, 1, args.length))) : "Kicked by a staff member.";
        target.kick(Component.text(reason));
        broadcastModeration(sender.getName(), "kicked", target.getName(), null);
        auditModeration("KICK", sender, target.getName(), reason);
        sendCore(sender, "Kicked " + target.getName() + ".");
    }

    private void handleTempban(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.tempban")) { sendCore(sender, "You do not have permission to temp-ban players."); return; }
        if (args.length < 2) { sendCore(sender, "Usage: /tempban <player> <duration> [reason]"); return; }
        Player online = Bukkit.getPlayerExact(args[0]);
        if (online == null && !isConsole(sender)) { sendCore(sender, "In-game staff must target online players so rank protection can be checked."); return; }
        if (sender instanceof Player actor && online != null && (rankMuteService == null || !rankMuteService.canModerate(actor, online))) {
            sendCore(sender, "You may only temp-ban lower-ranked players; bypass ranks are protected."); return;
        }
        VoucherExpiry.Parsed expiry;
        try { expiry = VoucherExpiry.parse(args[1], Instant.now()); }
        catch (IllegalArgumentException invalid) { sendCore(sender, invalid.getMessage()); return; }
        if (expiry.permanent() || expiry.expiresAt() == null) { sendCore(sender, "Use /ban for permanent bans; /tempban requires a finite duration."); return; }
        String reason = args.length > 2 ? cleanReason(String.join(" ", Arrays.copyOfRange(args, 2, args.length))) : "Temporarily banned by a staff member.";
        if (online != null) online.ban(reason, expiry.expiresAt(), sender.getName(), true);
        else Bukkit.getOfflinePlayer(args[0]).ban(reason, expiry.expiresAt(), sender.getName());
        broadcastModeration(sender.getName(), "temp-banned", args[0], expiry.normalized());
        auditModeration("TEMPBAN", sender, args[0], expiry.normalized() + " — " + reason);
        sendCore(sender, "Temporarily banned " + args[0] + " for " + expiry.normalized() + ".");
    }

    private void handleBan(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.ban")) { sendCore(sender, "You do not have permission to permanently ban players."); return; }
        if (args.length < 1) { sendCore(sender, "Usage: /ban <player> [reason]"); return; }
        Player online = Bukkit.getPlayerExact(args[0]);
        if (online == null && !isConsole(sender)) { sendCore(sender, "In-game staff must target online players so rank protection can be checked."); return; }
        if (online != null && sender instanceof Player actor && (rankMuteService == null || !rankMuteService.canModerate(actor, online))) {
            sendCore(sender, "You may only ban lower-ranked players; bypass ranks are protected."); return;
        }
        String reason = args.length > 1 ? cleanReason(String.join(" ", Arrays.copyOfRange(args, 1, args.length))) : "Banned by a staff member.";
        if (online != null) online.ban(reason, (Instant) null, sender.getName(), true);
        else Bukkit.getOfflinePlayer(args[0]).ban(reason, (Instant) null, sender.getName());
        broadcastModeration(sender.getName(), "banned", args[0], "Permanent");
        auditModeration("BAN", sender, args[0], "Permanent — " + reason);
        sendCore(sender, "Permanently banned " + args[0] + ".");
    }

    private void handleBanIp(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.banip")) { sendCore(sender, "You do not have permission to ban IP addresses."); return; }
        if (args.length < 1) { sendCore(sender, "Usage: /ban-ip <online-player|ip-address> [duration] [reason]"); return; }
        Player target = Bukkit.getPlayerExact(args[0]);
        Instant expiry = null;
        String durationLabel = "Permanent";
        int reasonStart = 1;
        if (args.length > 1) {
            try {
                VoucherExpiry.Parsed parsed = VoucherExpiry.parse(args[1], Instant.now());
                expiry = parsed.expiresAt(); durationLabel = parsed.permanent() ? "Permanent" : parsed.normalized(); reasonStart = 2;
            } catch (IllegalArgumentException ignored) {
                // when argument two is not a duration, treat it as the optional reason. I preserve the old shorthand so staff do not have to relearn a command just to add context.
            }
        }
        String reason = args.length > reasonStart ? cleanReason(String.join(" ", Arrays.copyOfRange(args, reasonStart, args.length))) : "IP banned by a staff member.";
        if (target != null) {
            if (sender instanceof Player actor && (rankMuteService == null || !rankMuteService.canModerate(actor, target))) {
                sendCore(sender, "You may only IP-ban lower-ranked players; bypass ranks are protected."); return;
            }
            target.banIp(reason, expiry, sender.getName(), true);
            broadcastModeration(sender.getName(), "banned the IP of", target.getName(), durationLabel);
            auditModeration("BAN_IP", sender, target.getName(), durationLabel + " — " + reason);
            sendCore(sender, "IP-banned " + target.getName() + ".");
            return;
        }
        if (!isConsole(sender)) { sendCore(sender, "Only console may ban a literal IP address; staff must select an online player."); return; }
        InetAddress address;
        try { address = parseIpLiteral(args[0]); }
        catch (UnknownHostException | IllegalArgumentException invalid) { sendCore(sender, "Enter a valid IPv4 or IPv6 literal, or an online player name."); return; }
        IpBanList list = Bukkit.getBanList(BanListType.IP);
        list.addBan(address, reason, expiry, sender.getName());
        // kick any currently connected players using the exact banned address after saving the IP ban. DNS would make an IP-ban command lie about what it banned; I will not turn it into a hostname lottery;
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.getAddress() != null && online.getAddress().getAddress().equals(address)) online.kick(Component.text("Your IP address has been banned."));
        }
        broadcastModeration(sender.getName(), "banned IP address", address.getHostAddress(), durationLabel);
        auditModeration("BAN_IP", sender, address.getHostAddress(), durationLabel + " — " + reason);
        sendCore(sender, "IP address banned: " + address.getHostAddress() + ".");
    }

    private void handleUnban(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.unban")) { sendCore(sender, "You do not have permission to unban players."); return; }
        if (args.length != 1) { sendCore(sender, "Usage: /unban <player>"); return; }
        ProfileBanList list = Bukkit.getBanList(BanListType.PROFILE);
        // pin getEntries() to BanEntry<PlayerProfile> so Java does not infer a wildcard capture (? super PlayerProfile). the explicit generic is a little ugly, but I would rather spell it out than invite a compiler tantrum.
        PlayerProfile profile = list.<BanEntry<PlayerProfile>>getEntries().stream()
                .map(BanEntry::getBanTarget)
                .filter(candidate -> candidate.getName() != null && candidate.getName().equalsIgnoreCase(args[0]))
                .findFirst().orElse(null);
        if (profile == null) { sendCore(sender, "No active player ban was found for that name."); return; }
        if (profile.getId() == null) { sendCore(sender, "That ban has no UUID and cannot be safely rank-checked."); return; }
        Runnable pardon = () -> {
            if (!list.isBanned(profile)) { sendCore(sender, "That player is not currently banned."); return; }
            list.pardon(profile);
            broadcastModeration(sender.getName(), "unbanned", profile.getName() == null ? args[0] : profile.getName(), null);
            auditModeration("UNBAN", sender, profile.getName() == null ? args[0] : profile.getName(), "");
            sendCore(sender, "Unbanned " + (profile.getName() == null ? args[0] : profile.getName()) + ".");
        };
        if (sender instanceof Player actor) {
            if (rankMuteService == null) { sendCore(sender, "LuckPerms is unavailable; rank protection cannot be checked."); return; }
            rankMuteService.canModerate(actor.getUniqueId(), profile.getId()).whenComplete((allowed, error) -> Bukkit.getScheduler().runTask(this, () -> {
                if (error != null || !Boolean.TRUE.equals(allowed)) sendCore(sender, "You may only unban a player whose rank is lower than your own.");
                else pardon.run();
            }));
        } else pardon.run();
    }

    private void handleUnbanIp(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.unbanip")) { sendCore(sender, "You do not have permission to unban IP addresses."); return; }
        if (args.length != 1) { sendCore(sender, "Usage: /unban-ip <ip-address>"); return; }
        InetAddress address;
        try { address = parseIpLiteral(args[0]); }
        catch (UnknownHostException | IllegalArgumentException invalid) { sendCore(sender, "Enter a valid IPv4 or IPv6 literal."); return; }
        IpBanList list = Bukkit.getBanList(BanListType.IP);
        if (!list.isBanned(address)) { sendCore(sender, "That IP address is not currently banned."); return; }
        list.pardon(address);
        broadcastModeration(sender.getName(), "unbanned IP address", address.getHostAddress(), null);
        auditModeration("UNBAN_IP", sender, address.getHostAddress(), "");
        sendCore(sender, "Unbanned IP address " + address.getHostAddress() + ".");
    }

    private InetAddress parseIpLiteral(String input) throws UnknownHostException {
        String value = input == null ? "" : input.trim();
        // only parse numeric IP literals; never resolve arbitrary hostnames or perform DNS lookups for ban commands. A ban command is not a hostname investigation; DNS stays out of this business.
        if (IPV4_SHAPE.matcher(value).matches()) {
            String[] octets = value.split("\\.");
            for (String octet : octets) if (Integer.parseInt(octet) > 255) throw new IllegalArgumentException("IPv4 octet is out of range.");
        } else if (!value.contains(":") || !IPV6_SHAPE.matcher(value).matches()) {
            throw new IllegalArgumentException("Not an IP literal.");
        }
        return InetAddress.getByName(value);
    }

    private void broadcastModeration(String moderator, String action, String target, String duration) {
        String template = getConfig().getString("moderation.broadcast-message", "<red>%moderator% <gray>has <yellow>%action% <white>%target%<gray>%duration%<gray>.");
        String durationText = duration == null || duration.isBlank() ? "" : " for " + duration;
        String message = template.replace("%moderator%", moderator).replace("%action%", action)
                .replace("%target%", target).replace("%duration%", durationText);
        // moderation events have a dedicated global [AzzamSecurity] identity.
        broadcastDomain("security", message);
    }

    private void auditModeration(String action, CommandSender sender, String target, String details) {
        getLogger().info("Moderation: " + action + " actor=" + sender.getName() + " target=" + target + " details=" + cleanReason(details));
        debug("moderation-action=" + action + " actor=" + sender.getName() + " target=" + target);
    }

    private boolean hasAccess(CommandSender sender, String permission) {
        // the OP bypass applies consistently to nested administrative checks, including quest and bank management. authorization should not change personality halfway down a subcommand tree.
        return isConsole(sender) || sender.isOp() || sender.hasPermission(permission);
    }

    private boolean isConsole(CommandSender sender) { return sender instanceof ConsoleCommandSender; }

    private String cleanReason(String input) {
        // normalize once, keep moderation reasons single-line, and bound their stored/broadcast size. moderation logs are not a pastebin for somebody’s essay.
        if (input == null) return "";
        String normalized = input.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').trim().replaceAll(" +", " ");
        return normalized.substring(0, Math.min(180, normalized.length()));
    }

    // action-specific identities keep server-wide messages recognizable without reusing a generic plugin prefix.
    private void sendDomain(CommandSender sender, String domain, String message) {
        String prefix = getConfig().getString("messages.action-prefixes." + domain, "<white>[<white>AzzamInfo<white>] <reset>");
        // miniMessage tags in domain templates render as Adventure components; old &-formatted prefixes still work. the compatibility layer is here for existing server text, not as an excuse to add a third format.
        sender.sendMessage(parseConfiguredMessage(prefix + message));
    }

    // global moderation/economy/shop/reward events use their dedicated action prefix and the same MiniMessage parser.
    private void broadcastDomain(String domain, String message) {
        String prefix = getConfig().getString("messages.action-prefixes." + domain, "<white>[<white>AzzamInfo<white>] <reset>");
        Bukkit.broadcast(parseConfiguredMessage(prefix + message));
    }

    private void send(CommandSender sender, String message) {
        // remove the generic public [SERVER] message type; unclassified responses use the dedicated information identity.
        sendDomain(sender, "info", message);
    }

    private void sendCore(CommandSender sender, String message) {
        // administrative responses support MiniMessage formatting while preserving existing legacy-config colors.
        String prefix = getConfig().getString("messages.core-prefix", "<white>[<white>AzzamCore<white>] <reset>");
        sender.sendMessage(parseConfiguredMessage(prefix + message));
    }

    // route every domain/core reply through the shared MiniMessage parser; old &/§ color codes remain compatible.
    private Component parseConfiguredMessage(String input) {
        return MiniMessageText.parse(input);
    }

    private void debug(String message) {
        if (getConfig().getBoolean("debug.enabled", false)) getLogger().info("[DEBUG] " + message);
    }

    private String safeArgs(String label, String[] args) {
        // never write voucher bearer codes or literal IP addresses into optional debug logs. debug output is not a public noticeboard for secrets.
        if (label.equals("redeem")) return "[redacted-code]";
        if (label.equals("ban-ip") || label.equals("unban-ip")) return "[IP arguments redacted]";
        if (label.equals("azzamcore") && args.length >= 3 && args[0].equalsIgnoreCase("voucher")
                && Set.of("info", "revoke", "resolve").contains(args[1].toLowerCase(Locale.ROOT))) return "[voucher-code redacted]";
        return String.join(" ", args);
    }

    private List<String> complete(CommandSender sender, String label, String[] args) {
        // route every registered label and argument position through the independently testable completion engine. completion needs both the root label and argument depth; treating every token alike would scramble the menu.
        return CommandCompletionEngine.complete(label, args, new CommandCompletionEngine.Context() {
            @Override public boolean console() { return isConsole(sender); }
            @Override public boolean has(String permission) { return hasAccess(sender, permission); }
            @Override public List<String> players() { return moderatableOnlinePlayers(sender); }
            // /paycash targets are not moderation targets; autocomplete every online name for ordinary players. recipient autocomplete is not a moderation feature; the two target sets stay in different boxes;
            @Override public List<String> allOnlinePlayers() { return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(); }
            @Override public List<String> mutedPlayers() { return mutedOnlinePlayers(sender); }
            // warning commands suggest only online players with warning records and lower-rank access. I keep the list actionable; suggesting somebody staff cannot warn is just autocomplete clutter.
            @Override public List<String> playersWithWarnings() {
                return Bukkit.getOnlinePlayers().stream()
                        .filter(target -> moderationRecords != null && moderationRecords.hasWarnings(target.getUniqueId()))
                        .filter(target -> !(sender instanceof Player actor) || (rankMuteService != null && rankMuteService.canModerate(actor, target)))
                        .map(Player::getName).toList();
            }
            // /unfreeze suggests only currently frozen online players, filtered through the same moderation policy. I will not serve yesterday's frozen-player list from a stale clipboard.
            @Override public List<String> frozenPlayers() {
                return Bukkit.getOnlinePlayers().stream()
                        .filter(target -> frozenPlayers.contains(target.getUniqueId()))
                        .filter(target -> !(sender instanceof Player actor) || (rankMuteService != null && rankMuteService.canModerate(actor, target)))
                        .map(Player::getName).toList();
            }
            @Override public List<String> muteDurations() { return AzzamCorePlugin.this.muteDurations(sender); }
            @Override public List<String> rankIds() {
                return rankCatalog == null ? List.of() : rankCatalog.ordered().stream().map(RankCatalog.RankDefinition::id).toList();
            }
            // rank-voucher completion exposes only actual premium upgrade targets, not DEV or staff ranks. a tab suggestion must not advertise a privilege the redemption path refuses to grant.
            @Override public List<String> premiumRanks() {
                return rankCatalog == null ? List.of() : rankCatalog.ordered().stream()
                        .filter(definition -> "premium".equalsIgnoreCase(definition.kind()))
                        .map(RankCatalog.RankDefinition::id).toList();
            }
            @Override public List<String> knownVouchers() { return vouchers.knownCodes(50); }
            @Override public List<String> availableVouchers() { return vouchers.availableCodes(50); }
            @Override public List<String> claimingVouchers() { return vouchers.claimingCodes(50); }
            @Override public List<String> transactionIds() { return exchanges.transactionIds(50); }
            @Override public List<String> pendingTransactions() { return exchanges.resolvableTransactionIds(50); }
            // ban-removal completion now offers only active targets from the corresponding Paper ban list. only active bans belong in the picker; dead entries are how staff stop trusting a tool;
            @Override public List<String> bannedProfiles() {
                // explicitly type the profile-ban entries to avoid a captured wildcard becoming Object. the type witness is unglamorous, but it saves the next edit from a cast-shaped pothole.
                return Bukkit.getBanList(BanListType.PROFILE).<BanEntry<PlayerProfile>>getEntries().stream()
                        .map(entry -> entry.getBanTarget().getName()).filter(java.util.Objects::nonNull).distinct().sorted().limit(50).toList();
            }
            @Override public List<String> bannedIps() {
                // explicitly type the IP-ban entries so completion maps InetAddress targets to strings. this is one of those compiler complaints that is correct, irritating, and worth listening to.
                return Bukkit.getBanList(BanListType.IP).<BanEntry<InetAddress>>getEntries().stream()
                        .map(entry -> entry.getBanTarget().getHostAddress()).distinct().sorted().limit(50).toList();
            }
            @Override public String currentExchangeRate() { return Long.toString(rates.currentRate()); }
        });
    }

    private List<String> moderatableOnlinePlayers(CommandSender sender) {
        if (sender instanceof Player actor && rankMuteService != null) {
            return Bukkit.getOnlinePlayers().stream().filter(target -> rankMuteService.canModerate(actor, target))
                    .map(Player::getName).toList();
        }
        if (isConsole(sender)) return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
        return List.of();
    }

    private List<String> mutedOnlinePlayers(CommandSender sender) {
        if (rankMuteService == null) return List.of();
        return Bukkit.getOnlinePlayers().stream().filter(rankMuteService::isDirectlyMuted)
                .filter(target -> !(sender instanceof Player actor) || rankMuteService.canModerate(actor, target))
                .map(Player::getName).toList();
    }

    private List<String> muteDurations(CommandSender sender) {
        if (rankMuteService == null) return List.of();
        String max = rankMuteService.maximumMuteDuration(sender);
        if (max.equalsIgnoreCase("1h")) return List.of("5m", "10m", "15m", "30m", "1h");
        return List.of("5m", "10m", "15m", "30m", "1h", "6h", "12h", "1d", "3d", "7d");
    }

    private void debugCommandRegistration() {
        debug("Native Paper commands registered: Gems, vouchers, daily/weekly rewards, moderation, and AzzamCore administration.");
    }
}

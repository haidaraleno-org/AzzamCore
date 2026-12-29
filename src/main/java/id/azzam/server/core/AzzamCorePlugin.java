package id.azzam.server.core;

import id.azzam.server.core.economy.PlayerPointsBridge;
import id.azzam.server.core.achievement.AchievementService;
import id.azzam.server.core.jobs.JobsPerkService;
import id.azzam.server.core.tips.TipsService;
import id.azzam.server.core.economy.PlayerPointsCommandGuard;
import id.azzam.server.core.economy.EconomyMenuService;
// Build 13: additive non-rank Gems store; existing exchange and premium-rank menus remain in EconomyMenuService.
// Changed: import the existing persistent vault service from the economy package to resolve the Build 11 compile error.
import id.azzam.server.core.economy.VaultMenuService;
import id.azzam.server.core.economy.VaultBridge;
import id.azzam.server.core.bank.BankService;
import id.azzam.server.core.bank.BankMenuService;
import id.azzam.server.core.bank.BankNpcService;
import id.azzam.server.core.npc.NpcDialogueMenuService;
import id.azzam.server.core.npc.NpcPresentationService;
import id.azzam.server.core.npc.NpcLocationStore;
import id.azzam.server.core.quest.QuestService;
import id.azzam.server.core.combat.CombatService;
import id.azzam.server.core.placeholder.AzzamPlaceholderExpansion;
import id.azzam.server.core.travel.TravelService;
import id.azzam.server.core.shop.BuyPriceRateService;
import id.azzam.server.core.shop.ShopBuyPriceFileService;
// Changed: apply the configurable PPN surcharge to Vault purchases after EconomyShopGUI finishes enabling.
import id.azzam.server.core.shop.ShopPurchaseTaxListener;
import id.azzam.server.core.reward.ClaimRewardService;
import id.azzam.server.core.moderation.ModerationRecordService;
import id.azzam.server.core.exchange.DailyRateService;
import id.azzam.server.core.exchange.ExchangeService;
import id.azzam.server.core.rank.LuckPermsRankAuditor;
import id.azzam.server.core.rank.MutedChatListener;
import id.azzam.server.core.rank.RankCatalog;
import id.azzam.server.core.rank.RankMuteService;
import id.azzam.server.core.rank.RankUpgradeService;
import id.azzam.server.core.storage.AtomicYamlStore;
import id.azzam.server.core.util.RupiahFormatter;
import id.azzam.server.core.voucher.VoucherExpiry;
import id.azzam.server.core.voucher.VoucherService;
import id.azzam.server.core.voucher.VoucherItemService;
import io.papermc.paper.ban.BanListType;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.luckperms.api.LuckPermsProvider;
import org.bukkit.BanEntry;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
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
// Changed: intercept console /eco give so manual money grants use the same income nerf and cash/bank cap as other server rewards.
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
// Changed: configured player messages can use MiniMessage while legacy ampersand configs remain supported.
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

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

    // Changed: all Vault consumers route server-generated overflow to a separate bank ledger while cash remains capped.
    private VaultBridge economy;
    private PlayerPointsBridge points;
    private BankService bankService;
    private BankMenuService bankMenus;
    private BankNpcService bankNpcs;
    private NpcDialogueMenuService npcDialogueMenus;
    private NpcPresentationService npcPresentation;
    private NpcLocationStore npcLocations;
    private CombatService combat;
    private long cashCap;
    private QuestService quests;
    private TravelService travel;
    private DailyRateService rates;
    private ExchangeService exchanges;
    private EconomyMenuService economyMenus;
    // Changed: persistent custom /vault storage is separate from EssentialsX userdata and PlayerPoints balances.
    private VaultMenuService vaultMenus;
    private VoucherService vouchers;
    private VoucherItemService voucherItems;
    // Build 13: separate store service owns new Gems product categories and their purchase journal.
    private id.azzam.server.core.economy.GemsShopService gemsShop;
    private AchievementService achievements;
    private TipsService tips;
    // Changed: optional Jobs Reborn level-up integration persists and applies small profession perks.
    private JobsPerkService jobsPerks;
    private RankCatalog rankCatalog;
    private LuckPermsRankAuditor rankAuditor;
    private RankMuteService rankMuteService;
    private RankUpgradeService rankUpgradeService;
    // Changed: Build 11 keeps shop-buy percentages, player rewards, and warning history in separate durable files.
    private BuyPriceRateService shopBuyRates;
    // Changed: maintain original shop buy values separately so UTC/manual rates update every visible item price without compounding.
    private ShopBuyPriceFileService shopBuyPriceFiles;
    // Changed: retain the optional EconomyShopGUI hook so /azzamcore reload can retry registration if the shop was unavailable.
    private ShopPurchaseTaxListener shopPurchaseTax;
    private ClaimRewardService claimRewards;
    private ModerationRecordService moderationRecords;
    private final Set<UUID> frozenPlayers = ConcurrentHashMap.newKeySet();
    // Changed: retain rate announcements made while the server is empty until the first player can receive them.
    private final List<DailyRateService.RateChange> pendingRateAnnouncements = new ArrayList<>();
    private final List<BuyPriceRateService.RateChange> pendingShopRateAnnouncements = new ArrayList<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        // Changed: register the join listener before daily-rate recovery can queue a startup announcement.
        Bukkit.getPluginManager().registerEvents(this, this);
        // Changed: ship the canonical rank registry once; never overwrite a server owner's manually maintained data file.
        File rankFile = new File(getDataFolder(), "rank-definitions.yml");
        if (!rankFile.exists()) saveResource("rank-definitions.yml", false);
        try {
            rankCatalog = RankCatalog.load(rankFile);
        } catch (IOException error) {
            getLogger().severe("Rank registry could not be loaded: " + error.getMessage());
            rankCatalog = null;
        }

        try {
            // Changed: wrap the existing Vault provider so every server deposit observes the cash cap and banks overflow.
            VaultBridge baseEconomy = VaultBridge.connect();
            points = PlayerPointsBridge.connect();
            bankService = new BankService(new AtomicYamlStore(getDataFolder().toPath().resolve("bank.yml")));
            cashCap = Math.max(1L, getConfig().getLong("economy.cash-cap", 1_000_000L));
            // Changed: all ordinary Vault income is reduced once at the provider boundary; player transfers and bank movements are exempt.
            double incomeMultiplier = Math.max(0.0, Math.min(1.0, getConfig().getDouble("economy.server-income-multiplier", 0.85)));
            economy = baseEconomy.installCashBankRouting(this, bankService, cashCap, incomeMultiplier);
            bankMenus = new BankMenuService(this, economy, bankService, cashCap);
            Bukkit.getPluginManager().registerEvents(bankMenus, this);
            // Changed: NPC conversations now use a shared chest-style GUI that Connect-managed Bedrock clients can interact with through standard inventory translation.
            npcDialogueMenus = new NpcDialogueMenuService();
            Bukkit.getPluginManager().registerEvents(npcDialogueMenus, this);
            travel = new TravelService(this, new AtomicYamlStore(getDataFolder().toPath().resolve("travel.yml")));
            Bukkit.getPluginManager().registerEvents(travel, this);
            // Changed: attach the broadcaster during rate-service construction so offline UTC-day changes are announced after restart.
            rates = new DailyRateService(this, new AtomicYamlStore(getDataFolder().toPath().resolve("state.yml")), this::announceRateChange);
            // Changed: daily buy-price percentages are persisted separately so two services never overwrite each other's YAML snapshots.
            // Changed: construct the rate store without rolling yet, so the live shop updater exists before any UTC change callback.
            shopBuyRates = new BuyPriceRateService(this, new AtomicYamlStore(getDataFolder().toPath().resolve("shop-buy-rate.yml")), null);
            shopBuyPriceFiles = new ShopBuyPriceFileService(this, new AtomicYamlStore(getDataFolder().toPath().resolve("shop-base-prices.yml")));
            // Changed: attach the visible-price updater before evaluating a date rollover, preventing a saved-but-unapplied rate.
            shopBuyRates.setChangeListener(this::announceShopRateChange);
            shopBuyRates.rollIfUtcDayChanged();
            claimRewards = new ClaimRewardService(this, economy, new AtomicYamlStore(getDataFolder().toPath().resolve("reward-claims.yml")));
            moderationRecords = new ModerationRecordService(new AtomicYamlStore(getDataFolder().toPath().resolve("moderation.yml")));
            exchanges = new ExchangeService(this, rates, economy, points,
                    new AtomicYamlStore(getDataFolder().toPath().resolve("transactions.yml")),
                    new AtomicYamlStore(getDataFolder().toPath().resolve("exchange-cooldowns.yml")));
            economyMenus = new EconomyMenuService(this, rates, exchanges, points);
            Bukkit.getPluginManager().registerEvents(economyMenus, this);
            // Changed: open a rank-scaled persistent vault without requiring a third-party vault plugin.
            vaultMenus = new VaultMenuService(this, new AtomicYamlStore(getDataFolder().toPath().resolve("vaults.yml")));
            Bukkit.getPluginManager().registerEvents(vaultMenus, this);
            // Changed: defer shop-price updates and PPN event registration until the loadbefore EconomyShopGUI plugins have enabled.
            Bukkit.getScheduler().runTask(this, () -> {
                applyCurrentShopBuyRate();
                shopPurchaseTax = new ShopPurchaseTaxListener(this);
                if (getConfig().getBoolean("taxes.shop-purchases.enabled", true) && !shopPurchaseTax.register()) {
                    getLogger().warning("PPN is enabled but the EconomyShopGUI purchase hook could not be registered; Rupiah shop purchases will not receive the tax until the hook is available.");
                }
            });
            // Changed: disable PlayerPoints command executors at the command-map level and guard raw player/server command events; keep only its internal API.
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
                // Changed: configure the Gems rank shop only after LuckPerms rank upgrades are available.
                economyMenus.configureRankShop(rankCatalog, rankUpgradeService);
                // Changed: AzzamCore supplies a live mute countdown while LPC continues enforcing the lpc.muted permission.
                Bukkit.getPluginManager().registerEvents(new MutedChatListener(this, rankMuteService), this);
            }
            // Changed: the NPC questline uses the same capped Vault cash route, internal Gems balance, and safe premium-rank service.
            // Changed: npc.yml is a separate durable placement registry; it never shares or overwrites player quest/bank state.
            npcLocations = new NpcLocationStore(new AtomicYamlStore(getDataFolder().toPath().resolve("npc.yml")));
            quests = new QuestService(this, new AtomicYamlStore(getDataFolder().toPath().resolve("quests.yml")), economy, points, rankUpgradeService, npcDialogueMenus, npcLocations);
            Bukkit.getPluginManager().registerEvents(quests, this);
            // Changed: the Banker NPC uses the same Bedrock-compatible dialogue GUI as the three named quest NPCs.
            bankNpcs = new BankNpcService(this, bankService, quests, economy, bankMenus, npcDialogueMenus, npcLocations);
            Bukkit.getPluginManager().registerEvents(bankNpcs, this);
            // Changed: saved NPC positions are restored on every restart; only deleting/re-setting the reference changes npc.yml.
            quests.restoreConfiguredNpcs();
            bankNpcs.restoreConfiguredNpc();
            // Changed: one shared listener hardens all tagged NPCs against damage and adds optional per-player-only head tracking.
            npcPresentation = new NpcPresentationService(this);
            Bukkit.getPluginManager().registerEvents(npcPresentation, this);
            npcPresentation.start();
            // Changed: combat tags, passive protection, danger zones, combat-log debt and unique cash notes share one persistent state file.
            combat = new CombatService(this, new AtomicYamlStore(getDataFolder().toPath().resolve("combat.yml")), bankService, economy);
            Bukkit.getPluginManager().registerEvents(combat, this);
            // Changed: report whether PlaceholderAPI accepted AzzamCore's expansion so unresolved TAB values are diagnosable at startup.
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
            // Changed: physical enchanted paper vouchers use the same single-use ledger and a durable queue for offline recipients.
            voucherItems = new VoucherItemService(this, vouchers,
                    new AtomicYamlStore(getDataFolder().toPath().resolve("pending-voucher-deliveries.yml")));
            Bukkit.getPluginManager().registerEvents(voucherItems, this);
            // Build 13: construct the new store after the physical voucher service so voucher products reuse its ledger/delivery queue.
            gemsShop = new id.azzam.server.core.economy.GemsShopService(this, points, voucherItems, economyMenus,
                    new AtomicYamlStore(getDataFolder().toPath().resolve("gems-store-purchases.yml")));
            Bukkit.getPluginManager().registerEvents(gemsShop, this);
            economyMenus.configureGemsShop(gemsShop);
            // Changed: create the 250-tier achievement catalogue with a separate progress ledger; rewards are claimed manually.
            achievements = new AchievementService(this, economy, points,
                    new AtomicYamlStore(getDataFolder().toPath().resolve("achievements.yml")),
                    new AtomicYamlStore(getDataFolder().toPath().resolve("achievement-progress.yml")));
            Bukkit.getPluginManager().registerEvents(achievements, this);
            bankMenus.setAchievementService(achievements);
            quests.setAchievementService(achievements);
            // Changed: public clickable tips rotate every five minutes without requiring a premium rank.
            tips = new TipsService(this);
            tips.start();
            // Changed: Jobs Reborn remains the job/XP backend; AzzamCore only adds level-based utility perks.
            jobsPerks = new JobsPerkService(this, new AtomicYamlStore(getDataFolder().toPath().resolve("job-perks.yml")));
            jobsPerks.start();
        } catch (Exception error) {
            getLogger().severe("AzzamCore could not connect to its required providers or load persistent state: " + error.getMessage());
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        // Changed: Paper BasicCommand registrations provide real command labels, per-command permissions, and argument suggestions.
        register("gems", "View your Gems balance and open the exchange menu.", null);
        register("exchangegems", "Exchange Rupiah into Gems using the current UTC daily rate.", null);
        // Changed: expose the live Gems rank-purchase shop as a standalone command as well as a main-menu button.
        register("rankshop", "Open the Gems premium rank shop.", null);
        // Changed: MVP+ and higher receive persistent rank-scaled personal storage through /vault.
        register("vault", "Open your personal premium vault.", "azzamcore.vault");
        register("redeem", "Redeem a single-use random voucher code.", null);
        register("daily", "Claim the current UTC daily cash and supply reward.", null);
        register("weekly", "Claim the current ISO-weekly cash and supply reward.", null);
        // Changed: bank separates spendable Vault cash from persistent savings; /paycash is the only player cash-transfer command.
        register("bank", "Open your bank account and move money between cash and bank.", null);
        // Changed: /dropcash creates a persistent, redeemable cash note without requiring a PvP death.
        register("dropcash", "Drop a redeemable cash note from your spendable cash balance.", null);
        register("paycash", "Transfer spendable cash to a nearby player within daily limits.", null);
        // Changed: NPC quest boards, spawn and RTP are public server progression/travel commands.
        register("quests", "Open your quest journal and claim NPC quest rewards.", null);
        // Changed: the 250-milestone achievement hall is open to every player and rewards require a manual claim.
        register("achievements", "Browse and manually claim achievement rewards.", null);
        // Changed: /passive is the public opt-in PvP protection toggle; actual protection is enforced by CombatService.
        register("passive", "Toggle temporary PvP protection.", "azzamcore.passive");
        register("spawn", "Teleport to the configured server spawn.", null);
        register("rtp", "Teleport to a random safe location inside the world border.", null);
        // Changed: register the custom /fly command for VIP+ spawn flight and MOD+ unrestricted flight/speed controls.
        register("fly", "Toggle rank-based flight or set MOD+ flight speed.", "azzamcore.fly");
        // Changed: premium members receive private playtime and last-seen utilities backed by Bukkit player data.
        // Changed: /playtime is a public utility available to every player, not a premium permission.
        register("playtime", "View your accumulated survival playtime.", null);
        register("seen", "View when another player was last online.", "azzamcore.seen");
        register("warn", "Record a rank-protected player warning.", "azzamcore.warn");
        register("warnings", "Inspect a player's warning history.", "azzamcore.warnings");
        register("clearwarnings", "Clear a player's warning history.", "azzamcore.clearwarnings");
        // Changed: /unwarn removes the most recent warning without erasing the full moderation history.
        register("unwarn", "Remove the most recent warning from a lower-ranked player.", "azzamcore.unwarn");
        register("freeze", "Freeze a lower-ranked online player in place.", "azzamcore.freeze");
        register("unfreeze", "Unfreeze a player.", "azzamcore.freeze");
        register("clearchat", "Clear public chat for every online player.", "azzamcore.clearchat");
        // Changed: the sensitive command root is OP/console by default and explicitly granted to DEV.
        register("azzamcore", "AZZAM SERVER administration: rate, shop-rate, rewards, vouchers, transactions, ranks, quests, and debug.", "azzamcore.admin");
        register("mute", "Temporarily apply the standalone MUTED rank overlay.", "azzamcore.mute");
        register("unmute", "Remove a player's temporary MUTED overlay.", "azzamcore.unmute");
        register("kick", "Kick a lower-ranked online player.", "azzamcore.kick");
        register("tempban", "Temporarily ban a lower-ranked player.", "azzamcore.tempban");
        // Changed: expose the requested hyphenated spelling as a first-class native Paper command as well.
        register("temp-ban", "Temporarily ban a lower-ranked player.", "azzamcore.tempban");
        register("ban", "Permanently ban a lower-ranked player.", "azzamcore.ban");
        register("ban-ip", "Ban a player's current IP address or a literal IP from console.", "azzamcore.banip");
        register("unban", "Remove a player-profile ban.", "azzamcore.unban");
        register("unban-ip", "Remove an IP-address ban.", "azzamcore.unbanip");

        // Changed: schedule the same read-only rank/plugin audit from the console after every plugin has registered permissions.
        scheduleStartupRankAudit();
        scheduleNextUtcRollover();
        // Changed: startup rate logs use the same Indonesian currency formatter as chat and GUI displays.
        getLogger().info("AzzamCore enabled. Current UTC date/time: " + UTC_DISPLAY.format(Instant.now())
                + "; rate: " + RupiahFormatter.format(rates.currentRate()) + " per Gem.");
    }

    @Override
    public void onDisable() {
        // Changed: flush batched achievements before restoring the original Vault provider.
        if (achievements != null) achievements.shutdown();
        // Changed: Jobs perks are persisted at each milestone; flush the current ledger cleanly on disable as well.
        if (jobsPerks != null) jobsPerks.saveNow();
        // Changed: release the highest-priority Vault wrapper so the original economy provider is restored on plugin disable/reload.
        Bukkit.getServicesManager().unregisterAll(this);
    }

    // Changed: automatically run /azzamcore rank audit at startup, with a configurable delay for late permission registration.
    // Changed: DEV access is based on actual LuckPerms group membership, never a wildcard-implied permission.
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

    // Changed: block direct and namespaced command-preprocess paths even if another plugin's command whitelist allows them.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRestrictedCoreCommand(PlayerCommandPreprocessEvent event) {
        if (!isAzzamCoreRoot(event.getMessage()) || canUseCoreCommand(event.getPlayer())) return;
        event.setCancelled(true);
        sendCore(event.getPlayer(), "You do not have permission to access AzzamCore administration.");
    }

    // Changed: remove the private root from the client command tree so unauthorized players do not see it in command suggestions.
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerCommandSend(PlayerCommandSendEvent event) {
        if (canUseCoreCommand(event.getPlayer())) return;
        event.getCommands().removeIf(command -> command.equalsIgnoreCase("azzamcore")
                || command.equalsIgnoreCase("azzamcore:azzamcore"));
    }

    private boolean isAzzamCoreRoot(String rawCommand) {
        if (rawCommand == null || !rawCommand.startsWith("/")) return false;
        String root = rawCommand.substring(1).trim().split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        return root.equals("azzamcore") || root.equals("azzamcore:azzamcore");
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
        // Changed: hold changes made before the first player joins so startup/offline-day rates are actually seen in-game.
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
            // Changed: deliver startup/empty-server exchange-rate notices when the first player joins.
            List<DailyRateService.RateChange> pending = new ArrayList<>(pendingRateAnnouncements);
            pendingRateAnnouncements.clear();
            pending.forEach(this::broadcastRateChange);
        }
        if (!pendingShopRateAnnouncements.isEmpty()) {
            // Changed: deliver shop buy-price rollover notices independently from the Gems currency-rate notices.
            List<BuyPriceRateService.RateChange> pending = new ArrayList<>(pendingShopRateAnnouncements);
            pendingShopRateAnnouncements.clear();
            pending.forEach(this::broadcastShopRateChange);
        }
    }

    private void broadcastRateChange(DailyRateService.RateChange change) {
        boolean manual = "console-manual".equalsIgnoreCase(change.source());
        boolean reset = "console-reset".equalsIgnoreCase(change.source());
        // Changed: manual overrides, UTC baseline resets, and automatic daily rolls have distinct public messages.
        String key = manual ? "messages.rate-manual-broadcast" : reset ? "messages.rate-reset-broadcast" : "messages.rate-daily-broadcast";
        String fallback = manual
                ? "&eThe exchange rate was manually changed to &6%rate% &7per Gem."
                : reset ? "&eThe Gems exchange rate was restored to today's automatic UTC value: &6%rate%&7."
                : "&7Today's Gems exchange rate is now &e%rate% &7per Gem (&f%date% UTC&7).";
        String message = getConfig().getString(key, fallback)
                .replace("%rate%", RupiahFormatter.format(change.newRate()))
                .replace("%previous_rate%", RupiahFormatter.format(change.previousRate()))
                .replace("%date%", change.utcDate());
        // Changed: exchange-rate announcements identify the economy system, not the generic server broadcast alias.
        broadcastDomain("economy", ChatColor.translateAlternateColorCodes('&', message));
        getLogger().info("Broadcast " + (manual ? "manual" : "daily") + " Gems rate change: "
                + RupiahFormatter.format(change.previousRate()) + " -> " + RupiahFormatter.format(change.newRate()));
    }


    private void announceShopRateChange(BuyPriceRateService.RateChange change) {
        // Changed: manual and UTC rate changes rewrite all live EconomyShopGUI buy values from their saved base ledger, then reload the visible menus.
        // Changed: the sell price follows today's buy rate and its separately configured 128-132% daily sell adjustment.
        applyShopBuyRate(change.newPercent(), shopBuyRates.effectiveSellPercent());
        // Changed: manual shop-rate edits and automatic UTC changes use distinct messages and never disappear while the server is empty.
        if (Bukkit.getOnlinePlayers().isEmpty()) {
            pendingShopRateAnnouncements.add(change);
            getLogger().info("Queued a shop buy-price rate announcement until a player joins.");
            return;
        }
        broadcastShopRateChange(change);
    }

    // Changed: initialize all displayed shop item prices from the persisted percentage after both plugins have enabled.
    private void applyCurrentShopBuyRate() {
        if (shopBuyRates != null) applyShopBuyRate(shopBuyRates.currentPercent(), shopBuyRates.effectiveSellPercent());
    }

    // Changed: apply the buy rate and the independently randomized sell adjustment to the actual live shop files.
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
        // Changed: console reset notices are distinct from manual edits and daily shop-rate generation.
        String key = manual ? "messages.shop-rate-manual-broadcast" : reset ? "messages.shop-rate-reset-broadcast" : "messages.shop-rate-daily-broadcast";
        String fallback = manual
                ? "&eShop buy rate changed to &6%rate%%&7; sell variation &6%sell_adjustment%%&7."
                : reset ? "&eShop rates restored to today's automatic UTC values: buy &6%rate%%&7; sell adjustment &6%sell_adjustment%%&7."
                : "&7Shop buy rate is &e%rate%%&7; sell variation &e%sell_adjustment%% &7(&f%date% UTC&7).";
        String message = getConfig().getString(key, fallback)
                .replace("%rate%", change.newPercent().stripTrailingZeros().toPlainString())
                .replace("%previous_rate%", change.previousPercent().stripTrailingZeros().toPlainString())
                .replace("%sell_adjustment%", change.newSellAdjustmentPercent().stripTrailingZeros().toPlainString())
                .replace("%date%", change.utcDate());
        // Changed: shop-rate changes use their own global announcement identity.
        broadcastDomain("shop", ChatColor.translateAlternateColorCodes('&', message));
        getLogger().info("Shop rates changed: buy " + change.previousPercent().toPlainString()
                + "% -> " + change.newPercent().toPlainString() + "%; sell adjustment "
                + change.previousSellAdjustmentPercent().toPlainString() + "% -> "
                + change.newSellAdjustmentPercent().toPlainString() + "% (" + change.source() + ").");
    }

    private void register(String label, String description, String permission) {
        // Changed: use Paper's native registration so AzzamCore replaces conflicting Essentials moderation labels directly.
        registerCommand(label, description, new RegisteredCommand(label, permission));
    }

    private void scheduleNextUtcRollover() {
        long delayMillis = rates.millisecondsUntilNextUtcMidnight();
        long delayTicks = Math.max(1L, (delayMillis + 49L) / 50L);
        Bukkit.getScheduler().runTaskLater(this, this::runUtcRolloverCheck, delayTicks);
    }

    private void runUtcRolloverCheck() {
        try {
            // Changed: UTC remains the sole rollover clock; local Windows/Jakarta timezone settings are never consulted.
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
            // Changed: /azzamcore has a dedicated hard gate; null/legacy command-whitelist rules can never make it public.
            if (label.equals("azzamcore")) {
                return canUseCoreCommand(sender);
            }
            // Changed: Bukkit operators receive the same AzzamCore command access regardless of their LuckPerms rank.
            return permission == null || isConsole(sender) || sender.isOp() || sender.hasPermission(permission);
        }

        @Override
        public void execute(CommandSourceStack source, String[] args) {
            CommandSender sender = source.getSender();
            // Changed: enforce the same root-command restriction at execution time as a defense in depth check.
            if (label.equals("azzamcore") && !canUse(sender)) {
                sendCore(sender, "You do not have permission to access AzzamCore administration.");
                return;
            }
            debug("command=" + label + " sender=" + sender.getName() + " utc=" + UTC_DISPLAY.format(Instant.now()) + " args=" + safeArgs(label, args));
            switch (label) {
                case "gems" -> handleGems(sender, args);
                case "exchangegems" -> handleExchange(sender, args);
                // Changed: the standalone rank shop command shares the menu entry point used by /gems.
                case "rankshop" -> handleRankShop(sender, args);
                // Changed: personal vaults are stored by UUID and exposed only to ranks with explicit vault permissions.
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
                // Changed: premium-only informational commands use read-only Bukkit player metadata.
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
            // Changed: hide every /azzamcore subcommand from players who cannot use the root command.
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
                // Changed: expose a read-only personal balance using PlayerPoints API rather than its disabled command surface.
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
        // Build 13: /gems shop opens the additive category store; exchange and ranks remain unchanged.
        if (args.length == 1 && args[0].equalsIgnoreCase("shop")) {
            if (gemsShop == null) sendDomain(sender, "economy", "The Gems Store is unavailable right now.");
            else gemsShop.openCategories(player);
            return;
        }
        sendDomain(sender, "economy", "Usage: /gems [balance|exchange|ranks|shop]");
    }

    // Changed: let players open the same Gems rank-shop offer menu directly without entering the main Gems overview first.
    private void handleRankShop(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) { sendDomain(sender, "ranks", "Only players can open the rank shop."); return; }
        if (args.length != 0) { sendDomain(sender, "ranks", "Usage: /rankshop"); return; }
        economyMenus.openRankShop(player);
    }

    // Changed: delegate /vault to the persistent premium vault menu; no player data is stored in Essentials userdata.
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
            // Changed: send one clear validation error instead of duplicating the failed amount message.
            sendDomain(sender, "economy", "Enter a whole-number Gem amount.");
        }
    }

    private void handleRedeem(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) { sendDomain(sender, "voucher", "Only players can redeem vouchers."); return; }
        if (args.length != 1) { sendDomain(sender, "voucher", "Usage: /redeem <code>"); return; }
        // Changed: rank vouchers may complete through LuckPerms asynchronously; reply on the server thread after the claim is finalized.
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

    // Changed: /bank exposes a GUI plus direct deposit/withdraw convenience subcommands; the bank balance is not Vault cash.
    private void handleBank(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) { sendDomain(sender, "economy", "The bank is available in-game only."); return; }
        // Changed: an unopened account always displays the Banker account-creation flow, never deposit/withdraw controls.
        if (!bankService.hasAccount(player.getUniqueId())) {
            if (bankNpcs != null) bankNpcs.openBankDialogue(player);
            else player.sendMessage(ChatColor.RED + "Bank account creation is temporarily unavailable. Please contact staff.");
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
                    // Changed: completed bank transfers count toward both players' lifetime achievement ledgers.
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

    // Changed: /paycash is proximity- and daily-limited; recipient cash overflow is denied rather than redirected to bank.
    private void handlePayCash(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) { sendDomain(sender, "economy", "Only players can use /paycash."); return; }
        if (args.length != 2) { sendDomain(sender, "economy", "Usage: /paycash <player> <amount>"); return; }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null || !target.isOnline()) { sendDomain(sender, "economy", "That player is not online."); return; }
        if (target.equals(player)) { sendDomain(sender, "economy", "You cannot pay yourself."); return; }
        // Changed: outstanding combat-log cash debt must be settled before a player can send cash to someone else.
        if (bankService.debtBalance(player.getUniqueId()) > 0.0) { sendDomain(sender, "economy", "You must repay your outstanding cash debt before using /paycash."); return; }
        if (!target.getWorld().equals(player.getWorld()) || target.getLocation().distanceSquared(player.getLocation())
                > Math.pow(getConfig().getDouble("bank.transfer-range-blocks", 8.0), 2)) {
            sendDomain(sender, "economy", "You must be within " + getConfig().getDouble("bank.transfer-range-blocks", 8.0) + " blocks of that player."); return;
        }
        final long amount;
        try { amount = Long.parseLong(args[1]); }
        catch (NumberFormatException error) { sendDomain(sender, "economy", "Enter a whole Rupiah amount."); return; }
        long perTransfer = getConfig().getLong("bank.maximum-player-transfer", 25_000L);
        long dailyLimit = getConfig().getLong("bank.daily-player-transfer-limit", 100_000L);
        if (amount < getConfig().getLong("bank.minimum-player-transfer", 1L) || amount > perTransfer) {
            sendDomain(sender, "economy", "Each cash transfer must be between " + RupiahFormatter.format(getConfig().getLong("bank.minimum-player-transfer", 100L)) + " and " + RupiahFormatter.format(perTransfer) + "."); return;
        }
        if (!bankService.canTransfer(player.getUniqueId(), amount, dailyLimit)) {
            sendDomain(sender, "economy", "You have reached your UTC daily /paycash limit."); return;
        }
        try {
            if (economy.balance(player) < amount) { sendDomain(sender, "economy", "You do not have enough spendable cash."); return; }
            if (economy.balance(target) + amount > cashCap) { sendDomain(sender, "economy", "That player's cash balance would exceed Rp " + RupiahFormatter.format(cashCap) + ". Player transfers cannot overflow into bank."); return; }
            if (!economy.withdraw(player, amount)) { sendDomain(sender, "economy", "The cash withdrawal could not be confirmed."); return; }
            if (!economy.depositPlayerTransfer(target, amount)) {
                economy.depositBankWithdrawal(player, amount); // Changed: exact rollback must bypass the server-income reduction.
                sendDomain(sender, "economy", "The transfer was denied. The recipient may be at the cash limit."); return;
            }
            if (!bankService.recordTransfer(player.getUniqueId(), amount)) {
                economy.withdraw(target, amount);
                economy.depositBankWithdrawal(player, amount); // Changed: restore the sender’s exact cash amount on persistence rollback.
                sendDomain(sender, "economy", "The transfer limit record failed; the transaction was rolled back."); return;
            }
            sendDomain(sender, "economy", "Sent " + RupiahFormatter.format(amount) + " cash to " + target.getName() + ".");
            sendDomain(target, "economy", "Received " + RupiahFormatter.format(amount) + " cash from " + player.getName() + ".");
        } catch (ReflectiveOperationException error) {
            getLogger().severe("/paycash transaction error: " + error.getMessage());
            sendDomain(sender, "economy", "The transfer could not be completed. Contact staff.");
        }
    }

    // Changed: keep achievement rewards opt-in; opening the menu never automatically claims completed tiers.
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

    // Changed: delegate /passive to the persistent PvP protection/combat state machine.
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
        // Changed: keep the existing no-argument toggle while exposing a MOD+-only speed subcommand without colliding with EssentialsX.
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
        // Changed: playtime is intentionally public; it only reads the calling player's own statistic.
        if (!(sender instanceof Player player)) {
            sendDomain(sender, "info", "This command is available to players only.");
            return;
        }
        if (args.length != 0) {
            sendDomain(sender, "info", "Usage: /playtime");
            return;
        }
        // Changed: Bukkit's PLAY_ONE_MINUTE statistic is stored in ticks; format it without exposing another player's stats.
        long totalSeconds = Math.max(0L, player.getStatistic(Statistic.PLAY_ONE_MINUTE) / 20L);
        long days = totalSeconds / 86_400L;
        long hours = (totalSeconds % 86_400L) / 3_600L;
        long minutes = (totalSeconds % 3_600L) / 60L;
        sendDomain(sender, "info", "Your total playtime: " + days + "d " + hours + "h " + minutes + "m.");
    }

    // Changed: MVP and higher can check a player's last login without exposing private IP or authentication information.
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
        // Changed: both freeze and unfreeze obey the same strict lower-rank target protection.
        if (sender instanceof Player actor && (rankMuteService == null || !rankMuteService.canModerate(actor, target))) {
            sendCore(sender, "You may only manage lower-ranked players; equal/higher and bypass ranks are protected."); return;
        }
        if (freeze) frozenPlayers.add(target.getUniqueId()); else frozenPlayers.remove(target.getUniqueId());
        String action = freeze ? "froze" : "unfroze";
        sendCore(sender, "You " + action + " " + target.getName() + ".");
        sendDomain(target, "security", freeze ? "&cYou have been frozen by staff." : "&aYou have been unfrozen.");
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
        // Changed: frozen players may rotate their view, but cannot change block coordinates until staff unfreezes them.
        if (event.getFrom().getBlockX() != event.getTo().getBlockX()
                || event.getFrom().getBlockY() != event.getTo().getBlockY()
                || event.getFrom().getBlockZ() != event.getTo().getBlockZ()) {
            event.setTo(event.getFrom().clone().setDirection(event.getTo().getDirection()));
        }
    }

    private void handleCore(CommandSender sender, String[] args) {
        // Changed: do not rely on CommandWhitelist; reject unauthorized senders before showing usage or subcommands.
        if (!canUseCoreCommand(sender)) {
            sendCore(sender, "You do not have permission to access AzzamCore administration.");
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
            // Changed: NPC placement/removal is a DEV-only in-game world edit, so staff choose the exact spawn location.
            case "npc" -> handleNpcAdmin(sender, Arrays.copyOfRange(args, 1, args.length));
            // Changed: privileged bank administration uses the persistent bank ledger, not Vault economy shortcuts.
            case "bank" -> handleAdminBank(sender, Arrays.copyOfRange(args, 1, args.length));
            // Changed: DEV controls the configurable automatic Danger Zone event without exposing its live coordinates.
            case "dangerzone" -> handleDangerZoneAdmin(sender, Arrays.copyOfRange(args, 1, args.length));
            // Changed: reload reads the newest config.yml values without resetting player ledgers or rank/quest data.
            case "reload" -> handleCoreReload(sender, Arrays.copyOfRange(args, 1, args.length));
            // Changed: dispatch the console-only routed payout commands instead of advertising them without an executable route.
            case "kitpayout" -> handleKitPayout(sender, Arrays.copyOfRange(args, 1, args.length));
            case "eco-give" -> handleControlledEcoGive(sender, Arrays.copyOfRange(args, 1, args.length));
            // Build 13: CrazyCrates can award Gems through PlayerPoints' API without enabling the unsafe /points command.
            case "crate-gems" -> handleCrateGems(sender, Arrays.copyOfRange(args, 1, args.length));
            default -> sendCoreHelp(sender);
        }
    }

    // Build 13: allow only the CrazyCrates console reward dispatcher to credit Gems through the PlayerPoints API.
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

    // Changed: /dropcash turns only spendable Vault cash into a persisted, one-use voucher; Bank funds are never silently debited.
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

    // Changed: /azzamcore bank is a separate DEV+ ledger-management surface and never touches Essentials/Vault cash.
    private void handleAdminBank(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.bank.manage")) {
            sendCore(sender, "Missing permission: azzamcore.bank.manage.");
            return;
        }
        if (bankService == null) { sendCore(sender, "The bank ledger is unavailable."); return; }
        if (args.length < 2) {
            sendCore(sender, "Usage: /azzamcore bank <balance|info|create|delete|set|add|remove|reset> <player|*|**> [amount]");
            return;
        }

        String action = args[0].toLowerCase(Locale.ROOT);
        String selector = args[1];
        if (!Set.of("balance", "info", "create", "delete", "set", "add", "remove", "reset").contains(action)) {
            sendCore(sender, "Unknown bank action. Use balance, info, create, delete, set, add, remove, or reset.");
            return;
        }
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

    // Changed: * resolves online players; ** resolves every known offline profile plus online players without duplicate UUIDs.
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

    // Changed: old offline profiles can have no display name; keep admin output useful without inventing a username.
    private static String safeOfflineName(OfflinePlayer player) {
        return player.getName() == null || player.getName().isBlank() ? player.getUniqueId().toString() : player.getName();
    }

    // Changed: route premium-kit cash through Vault instead of EssentialsX's internal /eco give implementation, which can bypass the Vault income policy.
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
            // Changed: VaultCashRouter applies the global income multiplier and sends cash-cap overflow to the bank.
            if (!economy.deposit(target, gross)) { sendCore(sender, "The premium kit payout could not be credited to " + target.getName() + "."); return; }
            sendDomain(target, "rewards", "Your premium kit cash reward was credited after the server income adjustment; any cash-cap overflow was routed to your bank.");
            sendCore(sender, "Issued the " + rank + " kit cash payout to " + target.getName() + " through the routed economy.");
        } catch (ReflectiveOperationException error) {
            sendCore(sender, "The premium kit payout failed: " + error.getMessage());
        }
    }

    // Changed: centralize administrator cash grants so the cash cap, income multiplier, and overflow-to-bank policy always apply.
    private void handleControlledEcoGive(CommandSender sender, String[] args) {
        if (!isConsole(sender)) { sendCore(sender, "Use the server console for controlled economy grants."); return; }
        if (args.length != 2) { sendCore(sender, "Usage: /azzamcore eco-give <player> <gross-amount>"); return; }
        final long amount;
        try { amount = Long.parseLong(args[1]); }
        catch (NumberFormatException invalid) { sendCore(sender, "Enter a positive whole Rupiah amount."); return; }
        if (amount < 1L || amount > VaultBridge.MAX_EXACT_INTEGER_AMOUNT) { sendCore(sender, "The grant amount is outside the supported range."); return; }
        OfflinePlayer target = Bukkit.getOfflinePlayer(args[0]);
        try {
            // Changed: manual grants now use exactly the same Vault router as quests, Jobs, and premium kit payouts.
            if (!economy.deposit(target, amount)) { sendCore(sender, "The economy grant could not be completed."); return; }
            sendCore(sender, "Granted " + RupiahFormatter.format(amount) + " gross to " + target.getName() + "; the configured income adjustment and cash/bank cap were applied.");
        } catch (ReflectiveOperationException error) {
            sendCore(sender, "The economy grant failed: " + error.getMessage());
        }
    }

    // Changed: block every player-issued EssentialsX /eco operation so no set/reset/give alias bypasses the cash ledger.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerEcoGive(PlayerCommandPreprocessEvent event) {
        String[] tokens = parseEcoCommand(event.getMessage());
        if (tokens == null) return;
        event.setCancelled(true);
        sendDomain(event.getPlayer(), "security", "Direct EssentialsX economy commands are disabled. Player cash is managed by /bank and /paycash.");
    }

    // Changed: only console /eco give is accepted, and it is rerouted through the income multiplier, cash cap, and bank overflow policy.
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

    // Changed: normalize namespaced and ordinary EssentialsX economy command roots before applying the same deny/reroute policy.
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

    // Changed: staff can place the built-in guide NPC at their current location; no external Citizens dependency is required.
    private void handleQuestAdmin(CommandSender sender, String[] args) {
        if (!hasAccess(sender, "azzamcore.quest.manage")) { sendCore(sender, "Missing quest-management permission."); return; }
        if (args.length == 3 && args[0].equalsIgnoreCase("npc") && args[1].equalsIgnoreCase("set")
                && sender instanceof Player player && quests != null) {
            if (quests.placeNpc(player, args[2])) return;
        }
        sendCore(sender, "Usage: /azzamcore quest npc set <town-steward|prospector|guard> (run in-game at the NPC location).");
    }

    // Changed: staff manage NPCs by their unique public references; old internal questline IDs remain readable for existing entities.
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
                // Changed: global removal continues to target only tagged AzzamCore quest NPCs, including legacy-tagged ones.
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
                // Changed: the NPC service already sends a specific failure reason; do not append a misleading generic usage error.
                return;
            }
            if (references.contains(kind)) {
                if (quests == null) sendCore(sender, "The quest NPC service is unavailable; check the AzzamCore startup log.");
                else quests.placeNpc(player, kind);
                // Changed: retain the placement service's safe-location, storage, and spawn-cleanup diagnostics on failure.
                return;
            }
        }
        sendCore(sender, "Usage: /azzamcore npc spawn banker [display name] | /azzamcore npc spawn town-steward|prospector|guard | /azzamcore npc remove <banker|town-steward|prospector|guard|all>.");
    }

    // Changed: keep the existing Danger Zone controls and add a private coordinate preview with a clickable center-teleport action.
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
                // Changed: use a real run-command click event so the player can confirm the teleport without typing another command.
                String prefix = getConfig().getString("messages.core-prefix", "&f[&fAzzamCore&f] &r");
                Component button = Component.text("[ TELEPORT TO CENTER ]", NamedTextColor.GREEN, TextDecoration.BOLD)
                        .clickEvent(ClickEvent.runCommand("/azzamcore dangerzone teleport confirm"))
                        .hoverEvent(HoverEvent.showText(Component.text("Click to teleport to the center of this active Danger Zone.", NamedTextColor.YELLOW)));
                sender.sendMessage(parseConfiguredMessage(prefix).append(button));
            } else sendCore(sender, "Run this subcommand in-game to receive the clickable teleport button.");
            return;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("teleport") && args[1].equalsIgnoreCase("confirm")) {
            if (!(sender instanceof Player player)) { sendCore(sender, "Only an in-game player can use the Danger Zone teleport button."); return; }
            // Changed: resolve the active center again at click time, so a stale chat button cannot teleport into a stopped/replaced zone.
            if (!combat.teleportToDangerZoneCenter(player)) {
                sendCore(sender, "Teleport failed or was cancelled. Check that the Danger Zone is still active and no other server rule blocked the move.");
                return;
            }
            sendCore(sender, "Teleported to the center of the active Danger Zone.");
            return;
        }
        sendCore(sender, "Usage: /azzamcore dangerzone <status|start|stop|teleport>. Schedule/size/world values are configurable in config.yml.");
    }

    // Changed: reload AzzamCore's latest settings without discarding balances, cooldowns, combat notes, quest progress, or vouchers.
    private void handleCoreReload(CommandSender sender, String[] args) {
        if (args.length != 0) { sendCore(sender, "Usage: /azzamcore reload"); return; }
        reloadConfig();
        sendCore(sender, "AzzamCore configuration reloaded. Persistent player data was preserved.");
        if (combat != null) combat.reloadSettings();
        if (shopBuyPriceFiles != null && shopBuyRates != null) Bukkit.getScheduler().runTask(this, this::applyCurrentShopBuyRate);
        // Changed: a previously unavailable optional EconomyShopGUI integration can be registered on the next config reload.
        if (shopPurchaseTax == null) shopPurchaseTax = new ShopPurchaseTaxListener(this);
        if (getConfig().getBoolean("taxes.shop-purchases.enabled", true) && !shopPurchaseTax.register()) {
            sendCore(sender, "PPN is enabled, but EconomyShopGUI's purchase hook is still unavailable. Check that EconomyShopGUI is installed and enabled.");
        }
    }

    private void handleRate(CommandSender sender, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("reset")) {
            // Changed: reset is a server-console-only operation and restores the saved automatic value for today's UTC date.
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
                // Changed: administrative rate inspection uses the same Rp 123.456,00 format as players see.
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
            // Changed: manual rate confirmation prints grouped Rupiah with two decimal places.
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
            // Changed: only console can restore today's automatic buy/sell percentages from their persisted daily snapshot.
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
            // Changed: keep /azzamcore shop-rate show focused on live percentages; omit the long formula/calculation display.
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
        // Changed: DEV may manually override the shop percentage with its explicit maintenance permission; normal Members/Admins cannot.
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
            // Changed: /azzamcore voucher give creates the server-side voucher and delivers an enchanted physical paper item.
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
                // Build 13: issue the new catalog-bound voucher reward types without changing the legacy Rupiah/Gems/rank grammar.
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
                    // Changed: enforce the exact rank-voucher grammar so completion and execution agree.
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
                    // Changed: after /azzamcore voucher is stripped, the supported grammar has at most five remaining arguments.
                    if (force && !isConsole(sender)) { sendCore(sender, "Only console may issue a forced rank voucher that can downgrade/override another rank."); return; }
                    // Changed: persist a canonical issuer marker so forced vouchers can only ever be redeemed when issued by the real server console.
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

    // Changed: build a colorful Adventure help panel with clickable command suggestions and permission-filtered sections.
    private void sendCoreHelp(CommandSender sender) {
        sender.sendMessage(Component.text("✦ AZZAMCORE COMMAND CENTER", NamedTextColor.GOLD, TextDecoration.BOLD));
        sender.sendMessage(Component.text("Choose a command below; click to insert its usage into chat.", NamedTextColor.GRAY));
        addHelpLine(sender, "/azzamcore rank list", "List registered server ranks", true);
        addHelpLine(sender, "/azzamcore rank benefits <rank>", "Inspect a rank's configured benefits", true);
        addHelpLine(sender, "/azzamcore rate show", "View the current Rupiah-to-Gems rate", true);
        if (hasAccess(sender, "azzamcore.shoprate.manage")) addHelpLine(sender, "/azzamcore shop-rate show", "Inspect dynamic shop buy pricing", true);
        if (hasAccess(sender, "azzamcore.voucher.manage")) {
            addHelpLine(sender, "/azzamcore voucher give <player|*|**> <cash-voucher|rank-voucher|gems-voucher|crate-key-voucher|reward-voucher> <value>", "Give a physical voucher item to online or offline players", true);
            addHelpLine(sender, "/azzamcore voucher issue <rupiah|gems> <amount> [expiry]", "Create a redeem-code voucher", true);
            addHelpLine(sender, "/azzamcore voucher issue rank <rank> [expiry]", "Create a premium-rank redeem code", true);
            addHelpLine(sender, "/azzamcore voucher issue crate-key <key-id> <amount> [expiry]", "Create a CrazyCrates virtual-key voucher", true);
            addHelpLine(sender, "/azzamcore voucher issue reward <reward-id> [expiry]", "Create a configured item/reward voucher", true);
        }
        if (hasAccess(sender, "azzamcore.transaction.manage")) addHelpLine(sender, "/azzamcore transaction status <id>", "Inspect exchange transactions", true);
        if (hasAccess(sender, "azzamcore.bank.manage")) {
            addHelpLine(sender, "/azzamcore bank info <player>", "Inspect a player's persistent bank ledger", true);
            addHelpLine(sender, "/azzamcore bank set|add|remove <player|*|**> <amount>", "Administer bank balances", true);
            addHelpLine(sender, "/azzamcore bank create|delete|reset <player|*|**>", "Manage bank-account records", true);
        }
        if (hasAccess(sender, "azzamcore.npc.manage")) {
            addHelpLine(sender, "/azzamcore npc spawn banker", "Place the Banker NPC at your current location", true);
            addHelpLine(sender, "/azzamcore npc remove all", "Remove AzzamCore NPCs and clear saved placements", true);
        }
        if (hasAccess(sender, "azzamcore.quest.manage")) addHelpLine(sender, "/azzamcore quest npc set town-steward", "Set a quest NPC location", true);
        if (hasAccess(sender, "azzamcore.dangerzone.manage")) {
            addHelpLine(sender, "/azzamcore dangerzone status", "Inspect the active Danger Zone event", true);
            // Changed: make the coordinate preview and clickable staff teleport discoverable in the admin help panel.
            addHelpLine(sender, "/azzamcore dangerzone teleport", "Show both zone corners and a clickable teleport to its center", true);
        }
        if (hasAccess(sender, "azzamcore.debug")) addHelpLine(sender, "/azzamcore debug status", "Inspect diagnostic logging", true);
        if (hasAccess(sender, "azzamcore.rank.audit")) addHelpLine(sender, "/azzamcore rank audit", "Run the read-only rank and plugin permission audit", true);
        if (hasAccess(sender, "azzamcore.admin")) addHelpLine(sender, "/azzamcore reload", "Reload supported AzzamCore settings", true);
        addHelpLine(sender, "/achievements", "Browse 250 tiered milestones and manually claim completed rewards", true);
        addHelpLine(sender, "/bank transfer <player> <amount>", "Transfer saved Rupiah to another open bank account", true);
        sender.sendMessage(Component.text("✦ Public commands: /help · /bank · /quests · /achievements · /rankshop", NamedTextColor.DARK_GRAY));
    }

    private void addHelpLine(CommandSender sender, String command, String description, boolean clickable) {
        Component line = Component.text("  • ", NamedTextColor.DARK_GRAY)
                .append(Component.text(command, NamedTextColor.AQUA, TextDecoration.BOLD)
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
            // Changed: validate a requested group before creating a singleton list, avoiding List.of(null) on mistyped rank IDs.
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
            // Changed: Build 11 audits every loaded plugin's registered permission nodes in addition to rank metadata.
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
                // Changed: when argument two is not a duration, it is treated as the optional reason.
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
        // Changed: kick any currently connected players using the exact banned address after saving the IP ban.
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
        // Changed: pin getEntries() to BanEntry<PlayerProfile> so Java does not infer a wildcard capture (? super PlayerProfile).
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
        // Changed: only parse numeric IP literals; never resolve arbitrary hostnames or perform DNS lookups for ban commands.
        if (IPV4_SHAPE.matcher(value).matches()) {
            String[] octets = value.split("\\.");
            for (String octet : octets) if (Integer.parseInt(octet) > 255) throw new IllegalArgumentException("IPv4 octet is out of range.");
        } else if (!value.contains(":") || !IPV6_SHAPE.matcher(value).matches()) {
            throw new IllegalArgumentException("Not an IP literal.");
        }
        return InetAddress.getByName(value);
    }

    private void broadcastModeration(String moderator, String action, String target, String duration) {
        String template = getConfig().getString("moderation.broadcast-message", "&c%moderator% &7has &e%action% &f%target%&7%duration%&7.");
        String durationText = duration == null || duration.isBlank() ? "" : " for " + duration;
        String message = template.replace("%moderator%", moderator).replace("%action%", action)
                .replace("%target%", target).replace("%duration%", durationText);
        // Changed: moderation events have a dedicated global [AzzamSecurity] identity.
        broadcastDomain("security", message);
    }

    private void auditModeration(String action, CommandSender sender, String target, String details) {
        getLogger().info("Moderation: " + action + " actor=" + sender.getName() + " target=" + target + " details=" + cleanReason(details));
        debug("moderation-action=" + action + " actor=" + sender.getName() + " target=" + target);
    }

    private boolean hasAccess(CommandSender sender, String permission) {
        // Changed: OP bypass applies consistently to nested administrative checks, including quest and bank management.
        return isConsole(sender) || sender.isOp() || sender.hasPermission(permission);
    }

    private boolean isConsole(CommandSender sender) { return sender instanceof ConsoleCommandSender; }

    private String cleanReason(String input) {
        // Changed: normalize once, keep moderation reasons single-line, and bound their stored/broadcast size.
        if (input == null) return "";
        String normalized = input.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').trim().replaceAll(" +", " ");
        return normalized.substring(0, Math.min(180, normalized.length()));
    }

    // Changed: action-specific identities keep server-wide messages recognizable without reusing a generic plugin prefix.
    private void sendDomain(CommandSender sender, String domain, String message) {
        String prefix = getConfig().getString("messages.action-prefixes." + domain, "&f[&fAzzamInfo&f] &r");
        // Changed: MiniMessage tags in domain templates render as Adventure components; old &-formatted prefixes still work.
        sender.sendMessage(parseConfiguredMessage(prefix + message));
    }

    // Changed: global moderation/economy/shop/reward events use their dedicated action prefix and the same MiniMessage parser.
    private void broadcastDomain(String domain, String message) {
        String prefix = getConfig().getString("messages.action-prefixes." + domain, "&f[&fAzzamInfo&f] &r");
        Bukkit.broadcast(parseConfiguredMessage(prefix + message));
    }

    private void send(CommandSender sender, String message) {
        // Changed: remove the generic public [SERVER] message type; unclassified responses use the dedicated information identity.
        sendDomain(sender, "info", message);
    }

    private void sendCore(CommandSender sender, String message) {
        // Changed: administrative responses support MiniMessage formatting while preserving existing legacy-config colors.
        String prefix = getConfig().getString("messages.core-prefix", "&f[&fAzzamCore&f] &r");
        sender.sendMessage(parseConfiguredMessage(prefix + message));
    }

    // Changed: one safe parser handles MiniMessage markup in new templates and falls back to legacy ampersand codes.
    private Component parseConfiguredMessage(String input) {
        if (input == null || input.isEmpty()) return Component.empty();
        if (input.indexOf('<') >= 0 && input.indexOf('>') > input.indexOf('<')) {
            try {
                return MiniMessage.miniMessage().deserialize(input);
            } catch (RuntimeException ignored) {
                // Unknown angle-bracket command arguments such as <player> remain literal through the legacy fallback.
            }
        }
        return LegacyComponentSerializer.legacyAmpersand().deserialize(input);
    }

    private void debug(String message) {
        if (getConfig().getBoolean("debug.enabled", false)) getLogger().info("[DEBUG] " + message);
    }

    private String safeArgs(String label, String[] args) {
        // Changed: never write voucher bearer codes or literal IP addresses into optional debug logs.
        if (label.equals("redeem")) return "[redacted-code]";
        if (label.equals("ban-ip") || label.equals("unban-ip")) return "[IP arguments redacted]";
        if (label.equals("azzamcore") && args.length >= 3 && args[0].equalsIgnoreCase("voucher")
                && Set.of("info", "revoke", "resolve").contains(args[1].toLowerCase(Locale.ROOT))) return "[voucher-code redacted]";
        return String.join(" ", args);
    }

    private List<String> complete(CommandSender sender, String label, String[] args) {
        // Changed: route every registered label and argument position through the independently testable completion engine.
        return CommandCompletionEngine.complete(label, args, new CommandCompletionEngine.Context() {
            @Override public boolean console() { return isConsole(sender); }
            @Override public boolean has(String permission) { return hasAccess(sender, permission); }
            @Override public List<String> players() { return moderatableOnlinePlayers(sender); }
            // Changed: /paycash targets are not moderation targets; autocomplete every online name for ordinary players.
            @Override public List<String> allOnlinePlayers() { return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(); }
            @Override public List<String> mutedPlayers() { return mutedOnlinePlayers(sender); }
            // Changed: warning commands suggest only online players with warning records and lower-rank access.
            @Override public List<String> playersWithWarnings() {
                return Bukkit.getOnlinePlayers().stream()
                        .filter(target -> moderationRecords != null && moderationRecords.hasWarnings(target.getUniqueId()))
                        .filter(target -> !(sender instanceof Player actor) || (rankMuteService != null && rankMuteService.canModerate(actor, target)))
                        .map(Player::getName).toList();
            }
            // Changed: /unfreeze suggests only currently frozen online players, filtered through the same moderation policy.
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
            // Changed: rank-voucher completion exposes only actual premium upgrade targets, not DEV or staff ranks.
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
            // Changed: ban-removal completion now offers only active targets from the corresponding Paper ban list.
            @Override public List<String> bannedProfiles() {
                // Changed: explicitly type the profile-ban entries to avoid a captured wildcard becoming Object.
                return Bukkit.getBanList(BanListType.PROFILE).<BanEntry<PlayerProfile>>getEntries().stream()
                        .map(entry -> entry.getBanTarget().getName()).filter(java.util.Objects::nonNull).distinct().sorted().limit(50).toList();
            }
            @Override public List<String> bannedIps() {
                // Changed: explicitly type the IP-ban entries so completion maps InetAddress targets to strings.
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

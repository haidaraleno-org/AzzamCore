package id.azzam.server.core.combat;

import id.azzam.server.core.bank.BankService;
import id.azzam.server.core.economy.VaultBridge;
import id.azzam.server.core.storage.AtomicYamlStore;
import id.azzam.server.core.util.RupiahFormatter;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.NamespacedKey;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Combat tagging, passive PvP protection, danger zones, combat-log penalties, and unique cash-note drops. */
public final class CombatService implements Listener {
    private final JavaPlugin plugin;
    private final AtomicYamlStore store;
    private final BankService bank;
    private final VaultBridge economy;
    private final NamespacedKey noteIdKey;
    private final NamespacedKey noteAmountKey;
    private final Map<UUID, Long> combatUntil = new HashMap<>();
    private final Map<UUID, Long> pendingPassiveDisable = new HashMap<>();
    // Changed: post-death protection has its own cancellable shutdown so it never shares/overwrites voluntary-passive state.
    private final Map<UUID, Long> pendingDeathProtectionDisable = new HashMap<>();
    private final Map<UUID, BossBar> visibleBars = new HashMap<>();
    // Changed: remember which clients currently show an AzzamCore timer so it can be cleared exactly when the state ends.
    private final Set<UUID> actionBarPlayers = new HashSet<>();
    private YamlConfiguration data;
    private boolean dangerActive;
    private long dangerEndsAt;
    private long nextDangerAt;
    private String dangerWorld;
    private double dangerCenterX;
    private double dangerCenterZ;
    private int dangerRadius;
    // Changed: this scoped marker lets the DEV's explicit teleport-into-zone action work without weakening ordinary combat teleport restrictions.
    private final ThreadLocal<UUID> dangerZoneAdminTeleport = new ThreadLocal<>();

    // Changed: return the active zone's horizontal X/Z bounds and a fresh safe center destination for the admin interaction.
    public record DangerZoneBounds(String worldName, double minX, double minZ, double maxX, double maxZ, Location center) {}

    public CombatService(JavaPlugin plugin, AtomicYamlStore store, BankService bank, VaultBridge economy) throws IOException {
        this.plugin = plugin;
        this.store = store;
        this.bank = bank;
        this.economy = economy;
        this.data = store.load();
        this.noteIdKey = new NamespacedKey(plugin, "cash-note-id");
        this.noteAmountKey = new NamespacedKey(plugin, "cash-note-amount");
        this.nextDangerAt = System.currentTimeMillis() + intervalMillis();
        // Changed: one task drives combat countdowns, passive timers, danger-zone transitions, and bossbar visibility.
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
        // Changed: refresh action-bar states twice per second so passive/combat indicators survive client expiry and server lag spikes.
        Bukkit.getScheduler().runTaskTimer(plugin, this::refreshActionBars, 1L, 10L);
    }

    /** Returns whether the player is currently protected by voluntary or post-death passive mode. */
    /** Changed: reloads live combat settings without discarding persistent tags, passive timers, cooldowns, or cash notes. */
    public synchronized void reloadSettings() {
        if (!plugin.getConfig().getBoolean("combat.danger-zone.enabled", true) && dangerActive) {
            stopDangerZone(false);
        }
        if (!dangerActive) nextDangerAt = System.currentTimeMillis() + intervalMillis();
        if (dangerActive) dangerRadius = Math.max(8, plugin.getConfig().getInt("combat.danger-zone.half-size-blocks", dangerRadius));
    }

    public synchronized boolean isPassive(Player player) {
        if (isInDangerZone(player.getLocation()) || isCombatTagged(player)) return false;
        long now = System.currentTimeMillis();
        String base = playerBase(player.getUniqueId());
        return data.getLong(base + ".passive-until", 0L) > now
                || data.getLong(base + ".death-protection-until", 0L) > now;
    }

    public synchronized boolean isCombatTagged(Player player) {
        return combatUntil.getOrDefault(player.getUniqueId(), 0L) > System.currentTimeMillis();
    }

    public synchronized boolean isInDangerZone(Location location) {
        if (!dangerActive || location == null || location.getWorld() == null
                || !location.getWorld().getName().equalsIgnoreCase(dangerWorld)) return false;
        // Changed: square-boundary math is shared with the dependency-free Danger Zone regression test.
        return CombatPolicyMath.insideSquare(location.getX(), location.getZ(), dangerCenterX, dangerCenterZ, dangerRadius);
    }

    /** Toggle passive mode; disabling it warns the player and re-enables PvP after five seconds. */
    public synchronized String togglePassive(Player player) {
        if (isInDangerZone(player.getLocation())) return "Passive mode is disabled inside the Danger Zone.";
        if (isCombatTagged(player)) return "You cannot change passive mode while in Combat Mode.";
        long now = System.currentTimeMillis();
        String base = playerBase(player.getUniqueId());
        boolean permanent = player.hasPermission("azzamcore.passive.permanent");
        // Changed: a naturally expired voluntary passive window starts its cooldown even if /passive is invoked before the next timer tick.
        if (!permanent && !expireVoluntaryPassive(player, now)) {
            long stalePassiveUntil = data.getLong(base + ".passive-until", 0L);
            if (stalePassiveUntil > 0L && stalePassiveUntil <= now) return "Passive-mode expiry could not be saved. Please try again.";
        }
        long deathProtection = data.getLong(base + ".death-protection-until", 0L);
        long voluntaryUntil = data.getLong(base + ".passive-until", 0L);
        boolean currentlyVoluntary = permanent ? data.getBoolean(base + ".passive-permanent", false) : voluntaryUntil > now;

        if (currentlyVoluntary) {
            if (permanent) {
                data.set(base + ".passive-permanent", false);
                saveQuietly("Could not disable permanent passive mode");
                long deathUntil = data.getLong(base + ".death-protection-until", 0L);
                return deathUntil > System.currentTimeMillis()
                        ? "Permanent voluntary passive mode disabled; post-death protection remains active for " + formatDuration(deathUntil - System.currentTimeMillis()) + "."
                        : "Permanent passive mode disabled. PvP is enabled for you.";
            }
            if (pendingPassiveDisable.containsKey(player.getUniqueId())) {
                pendingPassiveDisable.remove(player.getUniqueId());
                return "Your passive-mode shutdown was cancelled.";
            }
            long executeAt = now + 5_000L;
            pendingPassiveDisable.put(player.getUniqueId(), executeAt);
            player.sendMessage(ChatColor.RED + "PvP will be enabled in 5 seconds. Move to safety if you do not want to fight.");
            Bukkit.getScheduler().runTaskLater(plugin, () -> finishPassiveDisable(player.getUniqueId(), executeAt), 100L);
            return "Passive mode will turn off in 5 seconds. Run /passive again to cancel.";
        }

        // Changed: post-death protection remains a separate timer and can be voluntarily dismissed after the same five-second warning.
        if (deathProtection > now) {
            if (pendingDeathProtectionDisable.containsKey(player.getUniqueId())) {
                pendingDeathProtectionDisable.remove(player.getUniqueId());
                return "Your post-death protection shutdown was cancelled.";
            }
            long executeAt = now + 5_000L;
            pendingDeathProtectionDisable.put(player.getUniqueId(), executeAt);
            player.sendMessage(ChatColor.RED + "Your post-death protection will end in 5 seconds. Run /passive again to cancel.");
            Bukkit.getScheduler().runTaskLater(plugin, () -> finishDeathProtectionDisable(player.getUniqueId(), executeAt), 100L);
            return "Post-death protection will turn off in 5 seconds. Run /passive again to cancel.";
        }

        long cooldownUntil = data.getLong(base + ".passive-cooldown-until", 0L);
        if (!permanent && cooldownUntil > now) return "Passive mode is on cooldown for " + formatDuration(cooldownUntil - now) + ".";
        long duration = permanent ? Long.MAX_VALUE : passiveDuration(player);
        data.set(base + ".passive-until", permanent ? 0L : now + duration);
        data.set(base + ".passive-permanent", permanent);
        pendingPassiveDisable.remove(player.getUniqueId());
        if (!saveQuietly("Could not save passive mode")) return "Passive mode could not be saved. Try again.";
        return permanent ? "Permanent passive mode enabled." : "Passive mode enabled for " + formatDuration(duration) + ". PvP is disabled while it remains active.";
    }

    // Changed: naturally ending a voluntary passive session starts the configured re-use cooldown exactly once and durably.
    private synchronized boolean expireVoluntaryPassive(Player player, long now) {
        String base = playerBase(player.getUniqueId());
        if (data.getBoolean(base + ".passive-permanent", false)) return true;
        long passiveUntil = data.getLong(base + ".passive-until", 0L);
        if (passiveUntil <= 0L || passiveUntil > now) return true;
        String cooldownPath = base + ".passive-cooldown-until";
        long oldCooldown = data.getLong(cooldownPath, 0L);
        long cooldownMillis = passiveCooldown(player);
        long newCooldown = CombatPolicyMath.cooldownAfterPassiveExpiry(now, passiveUntil, oldCooldown, cooldownMillis);
        data.set(base + ".passive-until", 0L);
        data.set(cooldownPath, newCooldown);
        if (saveQuietly("Could not persist the naturally expired passive-mode cooldown")) return true;
        // Changed: roll back the in-memory expiry if persistence fails, preventing a free reactivation after a restart.
        data.set(base + ".passive-until", passiveUntil);
        data.set(cooldownPath, oldCooldown);
        return false;
    }

    private synchronized void finishPassiveDisable(UUID playerId, long expectedAt) {
        if (!Long.valueOf(expectedAt).equals(pendingPassiveDisable.get(playerId))) return;
        pendingPassiveDisable.remove(playerId);
        String base = playerBase(playerId);
        data.set(base + ".passive-until", 0L);
        data.set(base + ".passive-permanent", false);
        Player player = Bukkit.getPlayer(playerId);
        if (player != null && player.isOnline() && !isInDangerZone(player.getLocation())) {
            long cooldown = passiveCooldown(player);
            data.set(base + ".passive-cooldown-until", System.currentTimeMillis() + cooldown);
            long deathProtectionUntil = data.getLong(base + ".death-protection-until", 0L);
            player.sendMessage(deathProtectionUntil > System.currentTimeMillis()
                    ? ChatColor.YELLOW + "Your voluntary passive mode ended; post-death protection remains active for " + formatDuration(deathProtectionUntil - System.currentTimeMillis()) + "."
                    : ChatColor.RED + "Passive mode ended. PvP is now enabled for you.");
        }
        saveQuietly("Could not save passive-mode cooldown");
    }

    // Changed: finish only the death-protection timer; voluntary passive mode and its own cooldown are not modified.
    private synchronized void finishDeathProtectionDisable(UUID playerId, long expectedAt) {
        if (!Long.valueOf(expectedAt).equals(pendingDeathProtectionDisable.get(playerId))) return;
        pendingDeathProtectionDisable.remove(playerId);
        String base = playerBase(playerId);
        data.set(base + ".death-protection-until", 0L);
        saveQuietly("Could not save post-death protection shutdown");
        Player player = Bukkit.getPlayer(playerId);
        if (player != null && player.isOnline()) {
            long voluntaryUntil = data.getLong(base + ".passive-until", 0L);
            boolean permanent = data.getBoolean(base + ".passive-permanent", false);
            if (permanent || voluntaryUntil > System.currentTimeMillis()) {
                player.sendMessage(ChatColor.YELLOW + "Post-death protection ended; your separate voluntary passive mode remains active.");
            } else {
                player.sendMessage(ChatColor.RED + "Post-death protection ended. PvP is now enabled for you.");
            }
        }
    }

    private long passiveDuration(Player player) {
        if (player.hasPermission("azzamcore.passive.duration.mythic")) return plugin.getConfig().getLong("combat.passive.durations.mythic-seconds", 2_700L) * 1_000L;
        if (player.hasPermission("azzamcore.passive.duration.elite")) return plugin.getConfig().getLong("combat.passive.durations.elite-seconds", 2_400L) * 1_000L;
        if (player.hasPermission("azzamcore.passive.duration.mvpplus")) return plugin.getConfig().getLong("combat.passive.durations.mvpplus-seconds", 2_100L) * 1_000L;
        if (player.hasPermission("azzamcore.passive.duration.mvp")) return plugin.getConfig().getLong("combat.passive.durations.mvp-seconds", 1_800L) * 1_000L;
        if (player.hasPermission("azzamcore.passive.duration.vipplus")) return plugin.getConfig().getLong("combat.passive.durations.vipplus-seconds", 1_500L) * 1_000L;
        if (player.hasPermission("azzamcore.passive.duration.vip")) return plugin.getConfig().getLong("combat.passive.durations.vip-seconds", 1_200L) * 1_000L;
        return plugin.getConfig().getLong("combat.passive.duration-seconds", 900L) * 1_000L;
    }

    private long passiveCooldown(Player player) {
        if (player.hasPermission("azzamcore.passive.permanent")) return 0L;
        if (player.hasPermission("azzamcore.passive.cooldown.mythic")) return plugin.getConfig().getLong("combat.passive.cooldowns.mythic-seconds", 1_800L) * 1_000L;
        if (player.hasPermission("azzamcore.passive.cooldown.elite")) return plugin.getConfig().getLong("combat.passive.cooldowns.elite-seconds", 2_100L) * 1_000L;
        if (player.hasPermission("azzamcore.passive.cooldown.mvpplus")) return plugin.getConfig().getLong("combat.passive.cooldowns.mvpplus-seconds", 2_400L) * 1_000L;
        if (player.hasPermission("azzamcore.passive.cooldown.mvp")) return plugin.getConfig().getLong("combat.passive.cooldowns.mvp-seconds", 2_700L) * 1_000L;
        if (player.hasPermission("azzamcore.passive.cooldown.vipplus")) return plugin.getConfig().getLong("combat.passive.cooldowns.vipplus-seconds", 3_000L) * 1_000L;
        if (player.hasPermission("azzamcore.passive.cooldown.vip")) return plugin.getConfig().getLong("combat.passive.cooldowns.vip-seconds", 3_300L) * 1_000L;
        return plugin.getConfig().getLong("combat.passive.cooldown-seconds", 3_600L) * 1_000L;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerDamage(EntityDamageByEntityEvent event) {
        if (!plugin.getConfig().getBoolean("combat.enabled", true)) return;
        Player victim = event.getEntity() instanceof Player p ? p : null;
        Player attacker = playerDamager(event.getDamager());
        if (victim == null || attacker == null || victim.equals(attacker)) return;
        // Changed: danger-zone override is per player; a passive player outside the zone stays protected from an attacker inside it.
        if (isPassive(victim) || isPassive(attacker)) {
            event.setCancelled(true);
            return;
        }
        tagCombat(victim);
        tagCombat(attacker);
    }

    private synchronized void tagCombat(Player player) {
        long end = System.currentTimeMillis() + Math.max(1L, plugin.getConfig().getLong("combat.tag-seconds", 45L)) * 1_000L;
        combatUntil.put(player.getUniqueId(), end);
        pendingPassiveDisable.remove(player.getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCombatCommand(PlayerCommandPreprocessEvent event) {
        if (!plugin.getConfig().getBoolean("combat.enabled", true)) return;
        String[] parts = event.getMessage().substring(1).trim().split("\\s+");
        if (parts.length == 0) return;
        String root = parts[0].toLowerCase(Locale.ROOT);
        int colon = root.lastIndexOf(':');
        if (colon >= 0) root = root.substring(colon + 1);
        // Changed: intercept /heal and /feed even outside combat so their persistent cooldowns cannot be bypassed through EssentialsX.
        if (root.equals("heal") || root.equals("feed")) {
            handleRecoveryCommand(event, root, parts.length);
            return;
        }
        if (!isCombatTagged(event.getPlayer())) return;
        List<String> blocked = plugin.getConfig().getStringList("combat.blocked-teleport-commands");
        if (blocked.stream().map(value -> value.toLowerCase(Locale.ROOT)).anyMatch(root::equals)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(ChatColor.RED + "You cannot use teleport commands while in Combat Mode.");
        }
    }

    private void handleRecoveryCommand(PlayerCommandPreprocessEvent event, String command, int tokenCount) {
        Player player = event.getPlayer();
        String permission = "essentials." + command;
        if (!player.hasPermission(permission)) return; // Let EssentialsX issue its normal permission denial to unentitled ranks.
        event.setCancelled(true);
        if (tokenCount != 1) {
            player.sendMessage(ChatColor.RED + "You can only use /" + command + " on yourself.");
            return;
        }
        if (isCombatTagged(player) || isInDangerZone(player.getLocation())) {
            player.sendMessage(ChatColor.RED + "You cannot use /" + command + " during Combat Mode or inside a Danger Zone.");
            return;
        }
        // Changed: MOD+, Bukkit OPs, and explicit EssentialsX cooldown-bypass holders skip AzzamCore's own timer too.
        boolean bypassCooldown = player.isOp()
                || player.hasPermission("essentials.commandcooldowns.bypass")
                || player.hasPermission("essentials.commandcooldowns.bypass." + command)
                || player.hasPermission("essentials." + command + ".cooldown.bypass");
        long cooldownSeconds = Math.max(1L, plugin.getConfig().getLong("combat.utility-cooldowns." + command + "-seconds",
                command.equals("heal") ? 600L : 300L));
        String cooldownPath = playerBase(player.getUniqueId()) + ".utility-cooldowns." + command + "-until";
        if (!bypassCooldown) {
            long now = System.currentTimeMillis();
            long until = data.getLong(cooldownPath, 0L);
            if (until > now) {
                player.sendMessage(ChatColor.RED + "/" + command + " is on cooldown for " + formatDuration(until - now) + ".");
                return;
            }
            data.set(cooldownPath, now + cooldownSeconds * 1_000L);
            if (!saveQuietly("Could not persist premium /" + command + " cooldown")) {
                data.set(cooldownPath, until);
                player.sendMessage(ChatColor.RED + "Your recovery cooldown could not be saved. Try again later.");
                return;
            }
        }
        if (command.equals("heal")) {
            player.setHealth(player.getMaxHealth());
            player.setFireTicks(0);
        } else {
            player.setFoodLevel(20);
            player.setSaturation(20.0F);
        }
        player.sendMessage(ChatColor.GREEN + (command.equals("heal") ? "You have been healed." : "Your hunger has been restored.")
                + (bypassCooldown ? ChatColor.GRAY + " Your rank has no recovery cooldown." :
                ChatColor.GRAY + " Next use in " + formatDuration(cooldownSeconds * 1_000L) + "."));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCombatTeleport(PlayerTeleportEvent event) {
        // Changed: only the synchronous, DEV-authorized teleport into the active Danger Zone bypasses the normal combat teleport lock.
        UUID adminTeleportPlayer = dangerZoneAdminTeleport.get();
        if (adminTeleportPlayer != null && adminTeleportPlayer.equals(event.getPlayer().getUniqueId())) return;
        if (!plugin.getConfig().getBoolean("combat.enabled", true) || !isCombatTagged(event.getPlayer())) return;
        // Changed: teleport escapes are disabled by default even for portals; the opt-in exception is configurable for servers that prefer it.
        boolean allowPortals = plugin.getConfig().getBoolean("combat.allow-natural-portals-during-combat", false);
        PlayerTeleportEvent.TeleportCause cause = event.getCause();
        boolean portal = cause == PlayerTeleportEvent.TeleportCause.NETHER_PORTAL
                || cause == PlayerTeleportEvent.TeleportCause.END_PORTAL
                || cause == PlayerTeleportEvent.TeleportCause.END_GATEWAY;
        if (!(allowPortals && portal)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(ChatColor.RED + "Teleportation is blocked while you are in Combat Mode.");
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (plugin.getConfig().getBoolean("combat.enabled", true) && isCombatTagged(player)) applyCombatLogoutPenalty(player);
        combatUntil.remove(player.getUniqueId());
        pendingPassiveDisable.remove(player.getUniqueId());
        pendingDeathProtectionDisable.remove(player.getUniqueId());
        actionBarPlayers.remove(player.getUniqueId());
        removeBossBar(player.getUniqueId());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        // Changed: combat tags never survive reconnect; quit penalties and the additive /passive cooldown are stored instead.
        combatUntil.remove(event.getPlayer().getUniqueId());
        Player player = event.getPlayer();
        long cooldownUntil = data.getLong(playerBase(player.getUniqueId()) + ".passive-cooldown-until", 0L);
        if (cooldownUntil > System.currentTimeMillis()) {
            player.sendMessage(ChatColor.RED + "Your passive-mode cooldown has " + formatDuration(cooldownUntil - System.currentTimeMillis()) + " remaining.");
        }
        long deathUntil = data.getLong(playerBase(player.getUniqueId()) + ".death-protection-until", 0L);
        if (deathUntil > System.currentTimeMillis()) {
            player.sendMessage(ChatColor.GREEN + "Post-death protection is active for " + formatDuration(deathUntil - System.currentTimeMillis())
                    + ". Use /passive twice with the five-second warning to dismiss it early.");
        }
    }

    private void applyCombatLogoutPenalty(Player player) {
        long penalty = Math.max(0L, plugin.getConfig().getLong("combat.logout-cash-penalty", 500L));
        long remaining = penalty;
        try {
            long cash = Math.max(0L, (long) Math.floor(economy.balance(player)));
            long fromCash = Math.min(cash, remaining);
            if (fromCash > 0 && economy.withdraw(player, fromCash)) remaining -= fromCash;
            if (remaining > 0 && bank.hasAccount(player.getUniqueId())) {
                long bankBalance = Math.max(0L, (long) Math.floor(bank.balance(player.getUniqueId())));
                long fromBank = Math.min(bankBalance, remaining);
                if (fromBank > 0 && bank.withdraw(player.getUniqueId(), fromBank)) remaining -= fromBank;
            }
            if (remaining > 0 && !bank.addDebt(player.getUniqueId(), remaining)) {
                plugin.getLogger().severe("Could not persist combat logout debt for " + player.getUniqueId() + ". Manual reconciliation required: " + remaining);
            }
        } catch (ReflectiveOperationException error) {
            plugin.getLogger().severe("Could not apply combat logout cash penalty to " + player.getUniqueId() + ": " + error.getMessage());
        }
        String base = playerBase(player.getUniqueId());
        long oldUntil = data.getLong(base + ".passive-cooldown-until", 0L);
        long now = System.currentTimeMillis();
        long increment = Math.max(0L, plugin.getConfig().getLong("combat.passive.quit-cooldown-addition-seconds", 300L)) * 1_000L;
        // Changed: cumulative cooldown extension is overflow-safe and never capped by a hidden maximum.
        long newCooldownUntil = CombatPolicyMath.addCumulativeCooldown(now, oldUntil, increment);
        data.set(base + ".passive-cooldown-until", newCooldownUntil);
        saveQuietly("Could not persist combat logout penalty/cooldown");
        plugin.getLogger().warning("Combat-log penalty applied to " + player.getUniqueId() + "; remaining debt=" + remaining
                + "; added passive cooldown=" + increment / 1_000L + " seconds.");
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        // Changed: a death ends the victim's active combat tag; their separate five-minute post-death protection starts below.
        combatUntil.remove(victim.getUniqueId());
        pendingPassiveDisable.remove(victim.getUniqueId());
        pendingDeathProtectionDisable.remove(victim.getUniqueId());
        if (killer == null) return;
        // Changed: death protection is independent from voluntary passive mode and cannot be silently discarded by /passive.
        long protection = Math.max(0L, plugin.getConfig().getLong("combat.passive.death-protection-seconds", 300L));
        data.set(playerBase(victim.getUniqueId()) + ".death-protection-until", System.currentTimeMillis() + protection * 1_000L);
        boolean withdrawnForDeathNote = false;
        long uncommittedDeathNoteAmount = 0L;
        try {
            long cash = Math.max(0L, (long) Math.floor(economy.balance(victim)));
            long configuredMaximum = Math.max(0L, plugin.getConfig().getLong("combat.death-cash-drop-maximum", 500L));
            long scaleThreshold = Math.max(0L, plugin.getConfig().getLong("combat.death-cash-drop-scale-threshold", 5_000L));
            double scalePercent = plugin.getConfig().getDouble("combat.death-cash-drop-scale-percent", 10.0);
            // Changed: wallets above Rp 5.000 use a percentage-scaled drop ceiling instead of the old universal Rp 500 cap.
            long maximumDrop = CombatPolicyMath.deathCashDropCeiling(cash, configuredMaximum, scaleThreshold, scalePercent);
            if (maximumDrop > 0) {
                long amount = ThreadLocalRandom.current().nextLong(1L, maximumDrop + 1L);
                if (economy.withdraw(victim, amount)) {
                    withdrawnForDeathNote = true;
                    uncommittedDeathNoteAmount = amount;
                    ItemStack note = createCashNote(amount);
                    if (note != null) {
                        event.getDrops().add(note);
                        withdrawnForDeathNote = false; // The voucher is now committed to the death drops.
                        uncommittedDeathNoteAmount = 0L;
                    } else {
                        refundFailedVoucherWithdrawal(victim, amount, "PvP death cash-note creation");
                        withdrawnForDeathNote = false;
                        uncommittedDeathNoteAmount = 0L;
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            // Changed: unexpected item creation failures refund withdrawn cash unless the voucher entered the death drops.
            if (withdrawnForDeathNote) refundFailedVoucherWithdrawal(victim, uncommittedDeathNoteAmount, "PvP death cash-note failure");
            plugin.getLogger().warning("Could not create PvP death cash drop for " + victim.getUniqueId() + ": " + error.getMessage());
        }
        saveQuietly("Could not save post-death passive protection");
    }

    /** Creates a PDC-backed cash voucher only after its one-use serial has been durably recorded. */
    private ItemStack createCashNote(long amount) {
        if (amount < 1L) return null;
        String id = UUID.randomUUID().toString();
        String base = "cash-notes." + id;
        data.set(base + ".amount", amount);
        data.set(base + ".redeemed", false);
        if (!saveQuietly("Could not persist cash note")) {
            data.set(base, null);
            return null;
        }
        ItemStack paper = new ItemStack(Material.PAPER);
        ItemMeta meta = paper.getItemMeta();
        meta.displayName(Component.text("Cash Voucher — " + RupiahFormatter.format(amount), NamedTextColor.GOLD));
        meta.lore(List.of(Component.text("Cash value: " + RupiahFormatter.format(amount), NamedTextColor.GRAY),
                Component.text("Left-click to redeem this cash.", NamedTextColor.GRAY),
                Component.text("Serial: " + id.substring(0, 8), NamedTextColor.DARK_GRAY)));
        // Changed: an enchantment glint distinguishes Azzam cash vouchers from ordinary paper without changing their material.
        meta.addEnchant(Enchantment.UNBREAKING, 1, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        meta.getPersistentDataContainer().set(noteIdKey, PersistentDataType.STRING, id);
        meta.getPersistentDataContainer().set(noteAmountKey, PersistentDataType.LONG, amount);
        paper.setItemMeta(meta);
        return paper;
    }

    /** Drops an exact amount from the player's spendable cash as a persistent redeemable voucher. */
    public boolean dropCash(Player player, long amount) {
        if (amount < 1L || amount > VaultBridge.MAX_EXACT_INTEGER_AMOUNT) return false;
        boolean withdrawn = false;
        try {
            if (Math.floor(economy.balance(player)) < amount || !economy.withdraw(player, amount)) return false;
            withdrawn = true;
            ItemStack note = createCashNote(amount);
            if (note == null) {
                refundFailedVoucherWithdrawal(player, amount, "/dropcash voucher could not be saved");
                return false;
            }
            // Changed: only commit the cash withdrawal after Bukkit successfully creates the physical voucher drop.
            player.getWorld().dropItemNaturally(player.getLocation(), note);
            withdrawn = false;
            player.sendMessage(ChatColor.GREEN + "Dropped " + RupiahFormatter.format(amount) + " as a cash voucher.");
            return true;
        } catch (ReflectiveOperationException | RuntimeException error) {
            // Changed: failures before the item is dropped return the exact cash amount instead of silently destroying it.
            if (withdrawn) refundFailedVoucherWithdrawal(player, amount, "/dropcash exception");
            plugin.getLogger().warning("/dropcash failed for " + player.getUniqueId() + ": " + error.getMessage());
            return false;
        }
    }

    // Changed: a shared refund path protects both manual and death-generated vouchers if their item cannot be created or dropped.
    private void refundFailedVoucherWithdrawal(OfflinePlayer player, long amount, String context) {
        if (amount <= 0L) return;
        try {
            if (!economy.depositBankWithdrawal(player, amount)) {
                plugin.getLogger().severe("URGENT: failed to refund " + context + " for " + player.getUniqueId() + " (Rp " + amount + ").");
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            plugin.getLogger().severe("URGENT: exception while refunding " + context + " for " + player.getUniqueId() + ": " + error.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCashNoteRedeem(PlayerInteractEvent event) {
        if (event.getAction() != org.bukkit.event.block.Action.LEFT_CLICK_AIR
                && event.getAction() != org.bukkit.event.block.Action.LEFT_CLICK_BLOCK) return;
        ItemStack item = event.getItem();
        if (item == null || item.getType() != Material.PAPER || !item.hasItemMeta()) return;
        String noteId = item.getItemMeta().getPersistentDataContainer().get(noteIdKey, PersistentDataType.STRING);
        Long itemAmount = item.getItemMeta().getPersistentDataContainer().get(noteAmountKey, PersistentDataType.LONG);
        if (noteId == null || itemAmount == null) return;
        event.setCancelled(true);
        synchronized (this) {
            String base = "cash-notes." + noteId;
            long savedAmount = data.getLong(base + ".amount", 0L);
            if (savedAmount <= 0 || savedAmount != itemAmount || data.getBoolean(base + ".redeemed", false)) {
                event.getPlayer().sendMessage(ChatColor.RED + "This cash note is invalid or has already been redeemed.");
                return;
            }
            data.set(base + ".redeemed", true);
            if (!saveQuietly("Could not mark unique cash note redeemed")) {
                data.set(base + ".redeemed", false);
                event.getPlayer().sendMessage(ChatColor.RED + "The cash note could not be redeemed. Try again later.");
                return;
            }
            try {
                // Changed: cash-note proceeds are an exact player-to-player transfer; cash-cap overflow is preserved, not income-taxed.
                if (!economy.depositBankWithdrawal(event.getPlayer(), savedAmount)) {
                    data.set(base + ".redeemed", false);
                    saveQuietly("Could not roll back failed cash-note redemption");
                    event.getPlayer().sendMessage(ChatColor.RED + "Your cash note could not be credited. Keep it and contact staff.");
                    return;
                }
                item.setAmount(item.getAmount() - 1);
                event.getPlayer().sendMessage(ChatColor.GREEN + "Redeemed " + RupiahFormatter.format(savedAmount) + " from your cash voucher.");
            } catch (ReflectiveOperationException error) {
                data.set(base + ".redeemed", false);
                saveQuietly("Could not roll back exceptional cash-note redemption");
                plugin.getLogger().warning("Cash note redemption failed: " + error.getMessage());
            }
        }
    }

    private void tick() {
        long now = System.currentTimeMillis();
        if (!plugin.getConfig().getBoolean("combat.enabled", true)) {
            combatUntil.clear();
            if (dangerActive) stopDangerZone(false);
            for (UUID id : new ArrayList<>(visibleBars.keySet())) removeBossBar(id);
            return;
        }
        if (!dangerActive && now >= nextDangerAt && plugin.getConfig().getBoolean("combat.danger-zone.enabled", true)) startDangerZone(false);
        if (dangerActive && now >= dangerEndsAt) stopDangerZone(false);

        for (Player player : Bukkit.getOnlinePlayers()) {
            // Changed: natural passive expiry starts its cooldown even if the player never runs /passive again.
            expireVoluntaryPassive(player, now);
            long combatEnd;
            synchronized (this) { combatEnd = combatUntil.getOrDefault(player.getUniqueId(), 0L); }
            if (combatEnd <= now) {
                synchronized (this) { combatUntil.remove(player.getUniqueId()); }
                long passiveEnd = passiveEnd(player.getUniqueId());
                if (passiveEnd > now && !isInDangerZone(player.getLocation())) {
                    boolean permanentPassive = data.getBoolean(playerBase(player.getUniqueId()) + ".passive-permanent", false);
                    // Changed: permanent MOD+ passive protection receives a stable label instead of an overflowing Long.MAX_VALUE countdown.
                    // Changed: the separate 10-tick action-bar refresher owns this label to prevent gaps between sends.
                }
            }
            updateDangerBar(player, now);
        }
    }

    /** Keeps the highest-priority active state visible until its own timer ends. */
    private void refreshActionBars() {
        // Changed: refresh active states every 10 ticks and clear only AzzamCore's own last bar when its timer expires.
        if (!plugin.getConfig().getBoolean("combat.enabled", true)) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (actionBarPlayers.remove(player.getUniqueId())) player.sendActionBar(Component.empty());
            }
            return;
        }
        long now = System.currentTimeMillis();
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID playerId = player.getUniqueId();
            if (isInDangerZone(player.getLocation())) {
                player.sendActionBar(Component.text("DANGER ZONE  •  PvP forced", NamedTextColor.DARK_RED));
                actionBarPlayers.add(playerId);
                continue;
            }
            long combatEnd;
            synchronized (this) { combatEnd = combatUntil.getOrDefault(playerId, 0L); }
            if (combatEnd > now) {
                player.sendActionBar(Component.text("COMBAT MODE  •  " + Math.max(0L, (combatEnd - now + 999L) / 1_000L) + "s", NamedTextColor.RED));
                actionBarPlayers.add(playerId);
                continue;
            }
            long passiveUntil = passiveEnd(playerId);
            if (passiveUntil > now) {
                boolean permanentPassive = data.getBoolean(playerBase(playerId) + ".passive-permanent", false);
                String label = permanentPassive ? "PASSIVE  •  PERMANENT" : "PASSIVE  •  " + formatDuration(passiveUntil - now);
                player.sendActionBar(Component.text(label, NamedTextColor.GREEN));
                actionBarPlayers.add(playerId);
            } else if (actionBarPlayers.remove(playerId)) {
                // Changed: clear the stale AzzamCore timer on its first refresh after passive/combat/danger has ended.
                player.sendActionBar(Component.empty());
            }
        }
    }

    private synchronized long passiveEnd(UUID playerId) {
        String base = playerBase(playerId);
        if (data.getBoolean(base + ".passive-permanent", false)) return Long.MAX_VALUE;
        return Math.max(data.getLong(base + ".passive-until", 0L), data.getLong(base + ".death-protection-until", 0L));
    }

    private void updateDangerBar(Player player, long now) {
        boolean inside = dangerActive && isInDangerZone(player.getLocation());
        BossBar bar = visibleBars.get(player.getUniqueId());
        if (inside) {
            if (bar == null) {
                // Changed: read the Danger Zone bossbar title from config.yml so staff can customize the event UI.
                String title = plugin.getConfig().getString("combat.danger-zone.bossbar-title", "DANGER ZONE — PvP forced");
                bar = Bukkit.createBossBar(title, BarColor.RED, BarStyle.SOLID);
                visibleBars.put(player.getUniqueId(), bar);
                bar.addPlayer(player);
            }
            long total = Math.max(1L, dangerEndsAt - (dangerStartAt()));
            bar.setProgress(Math.max(0.0, Math.min(1.0, (double) (dangerEndsAt - now) / total)));
        } else removeBossBar(player.getUniqueId());
    }

    private long dangerStartAt() { return dangerEndsAt - Math.max(1L, plugin.getConfig().getLong("combat.danger-zone.duration-seconds", 420L)) * 1_000L; }

    private void removeBossBar(UUID playerId) {
        BossBar bar = visibleBars.remove(playerId);
        if (bar != null) bar.removeAll();
    }

    /** Starts a square danger zone without broadcasting its coordinates. */
    public synchronized boolean startDangerZone(boolean manual) {
        String worldName = plugin.getConfig().getString("combat.danger-zone.world", plugin.getConfig().getString("travel.rtp-world", "world"));
        World world = Bukkit.getWorld(worldName);
        if (world == null) return false;
        int radius = Math.max(8, plugin.getConfig().getInt("combat.danger-zone.half-size-blocks", 32));
        Location center = chooseDangerCenter(world, radius);
        if (center == null) return false;
        dangerWorld = world.getName();
        dangerCenterX = center.getX();
        dangerCenterZ = center.getZ();
        dangerRadius = radius;
        dangerActive = true;
        dangerEndsAt = System.currentTimeMillis() + Math.max(30L, plugin.getConfig().getLong("combat.danger-zone.duration-seconds", 420L)) * 1_000L;
        nextDangerAt = System.currentTimeMillis() + intervalMillis();
        String prefix = plugin.getConfig().getString("messages.action-prefixes.security", "&f[&fAzzamSecurity&f] &r");
        String message = ChatColor.translateAlternateColorCodes('&', prefix
                + plugin.getConfig().getString("combat.danger-zone.announcement", "A Danger Zone has appeared somewhere in the world! PvP is forced inside it."));
        Bukkit.broadcastMessage(message);
        plugin.getLogger().info("Danger Zone started in " + dangerWorld + " (coordinates hidden from players; half-size=" + radius + ").");
        return true;
    }

    public synchronized void stopDangerZone(boolean manual) {
        if (!dangerActive) return;
        dangerActive = false;
        dangerEndsAt = 0L;
        for (UUID id : new ArrayList<>(visibleBars.keySet())) removeBossBar(id);
        if (manual) {
            String prefix = plugin.getConfig().getString("messages.action-prefixes.security", "&f[&fAzzamSecurity&f] &r");
            Bukkit.broadcastMessage(ChatColor.translateAlternateColorCodes('&', prefix + "The active Danger Zone has been closed by staff."));
        }
        plugin.getLogger().info("Danger Zone ended.");
    }

    public synchronized String dangerZoneStatus() {
        if (!dangerActive) return "Danger Zone inactive. Next automatic start in " + formatDuration(Math.max(0L, nextDangerAt - System.currentTimeMillis())) + ".";
        return "Danger Zone active in " + dangerWorld + " (coordinates hidden); ends in " + formatDuration(Math.max(0L, dangerEndsAt - System.currentTimeMillis())) + ".";
    }

    // Changed: expose exact active X/Z boundaries only to the already permission-checked admin command; the zone remains hidden from public announcements.
    public synchronized DangerZoneBounds dangerZoneBounds() {
        if (!dangerActive) return null;
        World world = Bukkit.getWorld(dangerWorld);
        if (world == null) return null;
        int blockX = (int) Math.floor(dangerCenterX);
        int blockZ = (int) Math.floor(dangerCenterZ);
        Location center = new Location(world, dangerCenterX, world.getHighestBlockYAt(blockX, blockZ) + 1.0, dangerCenterZ);
        return new DangerZoneBounds(dangerWorld,
                dangerCenterX - dangerRadius, dangerCenterZ - dangerRadius,
                dangerCenterX + dangerRadius, dangerCenterZ + dangerRadius, center);
    }

    // Changed: send the authorized player to the current zone center and narrowly bypass only this teleport's combat-tag cancellation.
    public synchronized boolean teleportToDangerZoneCenter(Player player) {
        if (player == null || !player.isOnline()) return false;
        DangerZoneBounds bounds = dangerZoneBounds();
        if (bounds == null) return false;
        UUID previous = dangerZoneAdminTeleport.get();
        dangerZoneAdminTeleport.set(player.getUniqueId());
        try {
            return player.teleport(bounds.center());
        } finally {
            if (previous == null) dangerZoneAdminTeleport.remove();
            else dangerZoneAdminTeleport.set(previous);
        }
    }

    private long intervalMillis() {
        return Math.max(60L, plugin.getConfig().getLong("combat.danger-zone.interval-seconds", 1_800L)) * 1_000L;
    }

    private Location chooseDangerCenter(World world, int radius) {
        var border = world.getWorldBorder();
        double safeRadius = Math.max(1.0, border.getSize() / 2.0 - radius - 4.0);
        double centerX = border.getCenter().getX();
        double centerZ = border.getCenter().getZ();
        String spawnWorld = plugin.getConfig().getString("travel.spawn-world", "world");
        double spawnX = plugin.getConfig().getDouble("travel.spawn.x", 0.0);
        double spawnZ = plugin.getConfig().getDouble("travel.spawn.z", 0.0);
        double exclude = Math.max(0.0, plugin.getConfig().getDouble("combat.danger-zone.spawn-exclusion-radius", 96.0));
        for (int attempt = 0; attempt < 128; attempt++) {
            double x = centerX + ThreadLocalRandom.current().nextDouble(-safeRadius, safeRadius);
            double z = centerZ + ThreadLocalRandom.current().nextDouble(-safeRadius, safeRadius);
            Location candidate = new Location(world, x, world.getHighestBlockYAt((int) x, (int) z) + 1.0, z);
            if (!border.isInside(candidate)) continue;
            if (world.getName().equalsIgnoreCase(spawnWorld)
                    && Math.abs(x - spawnX) <= exclude + radius && Math.abs(z - spawnZ) <= exclude + radius) continue;
            return candidate;
        }
        return null;
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        if (event.getTo() == null) return;
        // Changed: refresh a danger-zone bossbar as soon as the player crosses the square boundary.
        if (event.getFrom().getBlockX() != event.getTo().getBlockX()
                || event.getFrom().getBlockZ() != event.getTo().getBlockZ()
                || event.getFrom().getWorld() != event.getTo().getWorld()) updateDangerBar(event.getPlayer(), System.currentTimeMillis());
    }

    private Player playerDamager(Entity damager) {
        if (damager instanceof Player player) return player;
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player player) return player;
        return null;
    }

    private boolean saveQuietly(String context) {
        try { store.save(data); return true; }
        catch (IOException error) { plugin.getLogger().severe(context + ": " + error.getMessage()); return false; }
    }

    private static String playerBase(UUID playerId) { return "players." + playerId; }
    private static String formatDuration(long millis) {
        // Changed: subtract-before-divide avoids overflow for permanent passive timestamps near Long.MAX_VALUE.
        long seconds = millis <= 0L ? 0L : 1L + ((millis - 1L) / 1_000L);
        long minutes = seconds / 60L;
        long remainder = seconds % 60L;
        return minutes > 0 ? minutes + "m " + remainder + "s" : remainder + "s";
    }
}

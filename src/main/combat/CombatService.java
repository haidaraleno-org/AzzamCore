package azzam.core.combat;


import azzam.core.bank.BankService;
import azzam.core.economy.VaultBridge;
import azzam.core.storage.AtomicYamlStore;
import azzam.core.util.RupiahFormatter;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import azzam.core.util.MiniMessageText;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.TNTPrimeEvent;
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
    // only player-placed or directly interacted explosives carry player attribution. An unrelated teleport does not inherit this exception; prefix matching would be a grotesque permission leak.
    private record BlockOrigin(UUID worldId, int x, int y, int z) {}
    private record TimedPlayerOwner(UUID playerId, long expiresAt) {}
    private record AttributedExplosion(UUID playerId, UUID worldId, double x, double y, double z, double radius, long expiresAt) {}
    private final Map<BlockOrigin, TimedPlayerOwner> explosiveBlockOwners = new HashMap<>();
    // keep a short exact-block record for TNT activated by a player's button or lever. when no trigger was recorded, the blast stays anonymous; the nearest player is not a witness, and I am not assigning blame by vibes.
    private final Map<BlockOrigin, TimedPlayerOwner> recentBlockInteractions = new HashMap<>();
    private final Map<UUID, TimedPlayerOwner> explosiveEntityOwners = new HashMap<>();
    private final Map<UUID, TimedPlayerOwner> primedTntOwners = new HashMap<>();
    private final List<AttributedExplosion> recentAttributedExplosions = new ArrayList<>();
    // a short marker lets entitled MOD+ use one Essentials /tp command during combat. I consume it on the matching event; leaving a reusable exemption would be a security hole with a welcome mat.
    private final Map<UUID, Long> pendingStaffTpUntil = new HashMap<>();
    // post-death protection has its own cancellable shutdown so it never shares or overwrites voluntary-passive state. these are two different promises with different expiry rules; sharing one timer would make the state machine a fucking mess.
    private final Map<UUID, Long> pendingDeathProtectionDisable = new HashMap<>();
    private final Map<UUID, BossBar> visibleBars = new HashMap<>();
    // remember which clients currently show an AzzamCore timer so it can be cleared exactly when the state ends. the action bar is presentation; I do not let a stale client display dictate the server combat clock.
    private final Set<UUID> actionBarPlayers = new HashSet<>();
    private YamlConfiguration data;
    private boolean dangerActive;
    private long dangerEndsAt;
    private long nextDangerAt;
    private String dangerWorld;
    private double dangerCenterX;
    private double dangerCenterZ;
    private int dangerRadius;
    // this scoped marker lets the DEV's explicit teleport-into-zone action work without weakening ordinary combat teleport restrictions. the exception is one named admin action, not a secret escape hatch for every teleport plugin.
    private final ThreadLocal<UUID> dangerZoneAdminTeleport = new ThreadLocal<>();

    // return the active zone's horizontal X/Z bounds and a fresh safe center destination for the admin interaction. staff need a safe landing as well as valid bounds; I am not calling a wall an acceptable destination.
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
        // one task drives combat countdowns, passive timers, danger-zone transitions, and bossbar visibility. I prefer one scheduler with a clear job to several refresh loops negotiating over the same bossbar.
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
        // refresh combat and passive indicators twice per second so client-side expiry does not hide server state. the client may forget its display; the server clock does not take the day off.
        Bukkit.getScheduler().runTaskTimer(plugin, this::refreshActionBars, 1L, 10L);
    }

    /** Returns whether the player is currently protected by voluntary or post-death passive mode. */
    /** reloads live combat settings without discarding persistent tags, passive timers, cooldowns, or cash notes. */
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
        // share the Danger Zone boundary calculation with its dependency-free regression test. I want the test running the exact same geometry as production; otherwise it is just a decorative green tick.
        return CombatPolicyMath.insideSquare(location.getX(), location.getZ(), dangerCenterX, dangerCenterZ, dangerRadius);
    }

    /** Toggle passive mode; disabling it warns the player and re-enables PvP after five seconds. */
    public synchronized String togglePassive(Player player) {
        if (isInDangerZone(player.getLocation())) return "Passive mode is disabled inside the Danger Zone.";
        if (isCombatTagged(player)) return "You cannot change passive mode while in Combat Mode.";
        long now = System.currentTimeMillis();
        String base = playerBase(player.getUniqueId());
        boolean permanent = player.hasPermission("azzamcore.passive.permanent");
        // natural passive expiry starts its cooldown immediately, even before the next timer tick. the stored deadline wins; a command arriving a tick late does not get to renegotiate the clock.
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
            MiniMessageText.send(player, "<red>PvP will be enabled in 5 seconds. Move to safety if you do not want to fight.");
            Bukkit.getScheduler().runTaskLater(plugin, () -> finishPassiveDisable(player.getUniqueId(), executeAt), 100L);
            return "Passive mode will turn off in 5 seconds. Run /passive again to cancel.";
        }

        // post-death protection has its own timer and may be dismissed after the five-second warning. it must not borrow voluntary-passive state; those are different promises to the player.
        if (deathProtection > now) {
            if (pendingDeathProtectionDisable.containsKey(player.getUniqueId())) {
                pendingDeathProtectionDisable.remove(player.getUniqueId());
                return "Your post-death protection shutdown was cancelled.";
            }
            long executeAt = now + 5_000L;
            pendingDeathProtectionDisable.put(player.getUniqueId(), executeAt);
            MiniMessageText.send(player, "<red>Your post-death protection will end in 5 seconds. Run /passive again to cancel.");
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

    // naturally ending a voluntary passive session starts the configured re-use cooldown exactly once and durably. otherwise the cooldown is decorative YAML; a config value that does nothing is a pretty shit feature.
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
        // roll back the in-memory expiry if persistence fails, preventing a free reactivation after a restart. I restore the last committed deadline; storage trouble is not a coupon for skipping the cooldown.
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
            // passive-mode transition notices use MiniMessage components instead of mixed legacy color concatenation. I keep this exemption narrow; broad combat bypasses are the sort of shortcut that turns into a cringe incident report.
            MiniMessageText.send(player, deathProtectionUntil > System.currentTimeMillis()
                    ? "<yellow>Your voluntary passive mode ended; post-death protection remains active for " + formatDuration(deathProtectionUntil - System.currentTimeMillis()) + "."
                    : "<red>Passive mode ended. PvP is now enabled for you.");
        }
        saveQuietly("Could not save passive-mode cooldown");
    }

    // finish only the death-protection timer; voluntary passive mode and its own cooldown are not modified. finishing the death timer leaves voluntary passive state alone; I refuse to blur two different contracts.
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
                MiniMessageText.send(player, "<yellow>Post-death protection ended; your separate voluntary passive mode remains active.");
            } else {
                MiniMessageText.send(player, "<red>Post-death protection ended. PvP is now enabled for you.");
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
        Player attacker = playerDamager(event.getDamager());
        // record direct player damage to creepers, End Crystals, and TNT minecarts as the source of their later blast. natural redstone remains environmental; the server may stop between events, so the captured UUID must survive. an online Player object is not a durable receipt.
        if (attacker != null && (event.getEntity() instanceof Creeper
                || event.getEntity() instanceof EnderCrystal
                || event.getEntity() instanceof ExplosiveMinecart)) {
            // retain the last player who struck an explosive entity for the full attribution window. a chain reaction can outlive the fuse event; the nearest spectator did not become the culprit, and that shortcut would be bullshit.
            long seconds = Math.max(30L, plugin.getConfig().getLong("combat.explosive-attribution-block-seconds", 1_200L));
            rememberEntityOwner(explosiveEntityOwners, event.getEntity(), attacker, seconds);
        }
        Player victim = event.getEntity() instanceof Player p ? p : null;
        if (victim == null) return;
        if (attacker == null) {
            // tag victims of player-attributed TNT, creeper, and firework blasts even when Bukkit reports only a generic explosion cause. the event lost its detail, not the attribution record; I keep the saved source instead of accepting a useless generic cause.
            if (isExplosionDamage(event.getCause())) applyAttributedExplosionDamage(victim, event);
            return;
        }
        if (victim.equals(attacker)) return;
        // danger-zone override is per player; a passive player outside the zone stays protected from an attacker inside it. the override belongs to its owner; I am not punishing bystanders for somebody else’s zone entry.
        if (isPassive(victim) || isPassive(attacker)) {
            event.setCancelled(true);
            return;
        }
        tagCombat(victim);
        tagCombat(attacker);
    }

    // match bed and respawn-anchor explosions by blast position because Bukkit supplies no damager entity. location is the only evidence left; I am not consulting a Ouija board for the missing source UUID.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onAttributedBlockExplosionDamage(EntityDamageEvent event) {
        if (event instanceof EntityDamageByEntityEvent || !(event.getEntity() instanceof Player victim)) return;
        if (!plugin.getConfig().getBoolean("combat.enabled", true) || !isExplosionDamage(event.getCause())) return;
        applyAttributedExplosionDamage(victim, event);
    }

    private void applyAttributedExplosionDamage(Player victim, EntityDamageEvent event) {
        UUID ownerId = attributedExplosionOwner(victim.getLocation());
        if (ownerId == null || ownerId.equals(victim.getUniqueId())) return;
        Player owner = Bukkit.getPlayer(ownerId);
        if (isPassive(victim) || (owner != null && isPassive(owner))) {
            event.setCancelled(true);
            return;
        }
        tagCombat(victim);
        if (owner != null) tagCombat(owner);
    }

    private static boolean isExplosionDamage(EntityDamageEvent.DamageCause cause) {
        return cause == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION
                || cause == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION;
    }

    // record placement and direct ignition as player sources; natural blasts remain environmental. I would rather leave a blast anonymous than pin it on the nearest online bystander.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExplosiveBlockPlace(BlockPlaceEvent event) {
        rememberExplosiveBlock(event.getBlockPlaced(), event.getPlayer());
    }

    // punching unstable TNT records the breaker as its owner. I expire that marker explicitly; a ghost exemption should not wander around the server.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerBreakUnstableTnt(BlockBreakEvent event) {
        if (!(event.getBlock().getBlockData() instanceof org.bukkit.block.data.type.TNT tntData)
                || !tntData.isUnstable()) return;
        explosiveBlockOwners.put(blockOrigin(event.getBlock()), timedOwner(event.getPlayer(), 20L));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExplosiveBlockInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) return;
        // remember the exact button/lever/block a player operated for two seconds, without treating nearby natural redstone as player-caused. two seconds is the evidence window; after that, blaming the old click would be bullshit with a timestamp.
        long now = System.currentTimeMillis();
        recentBlockInteractions.entrySet().removeIf(entry -> entry.getValue().expiresAt() <= now);
        recentBlockInteractions.put(blockOrigin(event.getClickedBlock()), timedOwner(event.getPlayer(), 2L));
        rememberExplosiveBlock(event.getClickedBlock(), event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExplosiveBlockIgnite(BlockIgniteEvent event) {
        // fireballs and other player-owned entities can ignite TNT without BlockIgniteEvent.getPlayer() being populated. the projectile can outlive the click; I keep the priming entity because Bukkit's event timeline gets weird as hell here.
        Player igniter = event.getPlayer();
        if (igniter == null && event.getIgnitingEntity() != null) igniter = playerDamager(event.getIgnitingEntity());
        if (igniter != null) rememberExplosiveBlock(event.getBlock(), igniter);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerAttributedTntPrime(TNTPrimeEvent event) {
        // preserve the entity or block that primes TNT so projectile hits and player-owned chain reactions retain attribution. the wrapper has already hidden enough context; I keep the original source.
        TimedPlayerOwner owner = event.getPrimingEntity() == null ? null : ownerForExplosiveEntity(event.getPrimingEntity());
        Block primingBlock = event.getPrimingBlock();
        if (owner == null && primingBlock != null) owner = liveBlockOwner(primingBlock);
        if (owner == null && primingBlock != null) owner = liveRecentBlockInteraction(primingBlock);
        // direct flint-and-steel/player activation is matched against the exact TNT block interaction. exact block comparison only; nearby TNT is not guilty by association, and I am not widening the blame radius.
        if (owner == null) owner = liveRecentBlockInteraction(event.getBlock());
        // a TNT block keeps its original placer when redstone primes it later. Dust is not a witness, and I do not accept testimony from the circuit.
        if (owner == null) owner = liveBlockOwner(event.getBlock());
        if (owner != null && owner.expiresAt() > System.currentTimeMillis()) {
            explosiveBlockOwners.put(blockOrigin(event.getBlock()), owner);
        }
    }

    // a player who lights a creeper is retained as the source; naturally ignited creepers remain environmental damage. Delayed explosions reuse the captured source instead of guessing again when the fuse expires.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerIgnitesCreeper(EntityCombustByEntityEvent event) {
        if (!(event.getEntity() instanceof Creeper creeper)) return;
        Player igniter = playerDamager(event.getCombuster());
        if (igniter != null) {
            // retain a player-lit creeper's source until the attribution timeout, even when the fuse is delayed. the original trigger owns the blast; the nearest spectator does not.
            long seconds = Math.max(30L, plugin.getConfig().getLong("combat.explosive-attribution-block-seconds", 1_200L));
            rememberEntityOwner(explosiveEntityOwners, creeper, igniter, seconds);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerPlacedExplosiveEntity(EntityPlaceEvent event) {
        // player-placed End Crystals and TNT minecarts retain their original placer until they explode or expire. keep the UUID, not a Player object that disappears when somebody logs out.
        Player placer = event.getPlayer();
        Entity entity = event.getEntity();
        if (placer == null || !(entity instanceof EnderCrystal || entity instanceof ExplosiveMinecart)) return;
        long seconds = Math.max(30L, plugin.getConfig().getLong("combat.explosive-attribution-block-seconds", 1_200L));
        rememberEntityOwner(explosiveEntityOwners, entity, placer, seconds);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPrimedTntSpawn(EntitySpawnEvent event) {
        if (!(event.getEntity() instanceof TNTPrimed tnt)) return;
        Player owner = tnt.getSource() == null ? null : playerDamager(tnt.getSource());
        TimedPlayerOwner tracked = owner == null ? ownerAtTntBlockOrigin(tnt.getLocation()) : timedOwner(owner, 20L);
        if (tracked != null) primedTntOwners.put(tnt.getUniqueId(), tracked);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAttributedEntityExplosion(EntityExplodeEvent event) {
        Entity entity = event.getEntity();
        TimedPlayerOwner owner = null;
        if (entity instanceof TNTPrimed tnt) owner = ownerForTnt(tnt);
        else if (entity instanceof Creeper || entity instanceof EnderCrystal || entity instanceof ExplosiveMinecart)
            owner = liveOwner(explosiveEntityOwners, entity.getUniqueId());
        if (owner != null) rememberExplosion(owner.playerId(), event.getLocation(), event.blockList());
        explosiveEntityOwners.remove(entity.getUniqueId());
        primedTntOwners.remove(entity.getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAttributedBlockExplosion(BlockExplodeEvent event) {
        // Paper reports AIR for this event, so use the block state captured before the explosion replaced it. the world has already moved on; asking it what used to be there is pure fiction.
        org.bukkit.block.BlockState explodedState = event.getExplodedBlockState();
        if (explodedState == null) return;
        Block explodedBlock = explodedState.getBlock();
        TimedPlayerOwner owner = liveBlockOwner(explodedBlock);
        if (owner != null) rememberExplosion(owner.playerId(), explodedState.getLocation().add(0.5, 0.5, 0.5), event.blockList());
        explosiveBlockOwners.remove(blockOrigin(explodedBlock));
    }

    private void rememberExplosiveBlock(Block block, Player player) {
        if (block == null || player == null || !isTrackedExplosiveBlock(block.getType())) return;
        long seconds = Math.max(30L, plugin.getConfig().getLong("combat.explosive-attribution-block-seconds", 1_200L));
        explosiveBlockOwners.put(blockOrigin(block), timedOwner(player, seconds));
    }

    private static boolean isTrackedExplosiveBlock(Material material) {
        return material == Material.TNT || material == Material.RESPAWN_ANCHOR || material.name().endsWith("_BED");
    }

    private static BlockOrigin blockOrigin(Block block) {
        return new BlockOrigin(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
    }

    private TimedPlayerOwner timedOwner(Player owner, long seconds) {
        return new TimedPlayerOwner(owner.getUniqueId(), System.currentTimeMillis() + Math.max(1L, seconds) * 1_000L);
    }

    private void rememberEntityOwner(Map<UUID, TimedPlayerOwner> owners, Entity entity, Player owner, long seconds) {
        owners.put(entity.getUniqueId(), timedOwner(owner, seconds));
    }

    private TimedPlayerOwner liveOwner(Map<UUID, TimedPlayerOwner> owners, UUID entityId) {
        TimedPlayerOwner owner = owners.get(entityId);
        if (owner != null && owner.expiresAt() > System.currentTimeMillis()) return owner;
        owners.remove(entityId);
        return null;
    }

    private TimedPlayerOwner liveRecentBlockInteraction(Block block) {
        TimedPlayerOwner owner = recentBlockInteractions.get(blockOrigin(block));
        if (owner != null && owner.expiresAt() > System.currentTimeMillis()) return owner;
        recentBlockInteractions.remove(blockOrigin(block));
        return null;
    }

    private TimedPlayerOwner liveBlockOwner(Block block) {
        BlockOrigin key = blockOrigin(block);
        TimedPlayerOwner owner = explosiveBlockOwners.get(key);
        if (owner != null && owner.expiresAt() > System.currentTimeMillis()) return owner;
        explosiveBlockOwners.remove(key);
        return null;
    }

    // match primed TNT only to its exact origin block. nearby owned explosives cannot claim an unrelated natural blast; proximity is not a chain of custody.
    private TimedPlayerOwner ownerAtTntBlockOrigin(Location location) {
        if (location == null || location.getWorld() == null) return null;
        return liveBlockOwner(location.getBlock());
    }

    private TimedPlayerOwner ownerForTnt(TNTPrimed tnt) {
        TimedPlayerOwner owner = liveOwner(primedTntOwners, tnt.getUniqueId());
        if (owner != null) return owner;
        Entity source = tnt.getSource();
        if (source != null && source != tnt) {
            // keep the original player UUID through chained TNT explosions, even after logout. a Player object is temporary; the source identity is not.
            if (source instanceof TNTPrimed sourceTnt) {
                TimedPlayerOwner chainOwner = liveOwner(primedTntOwners, sourceTnt.getUniqueId());
                if (chainOwner != null) return chainOwner;
            }
            TimedPlayerOwner sourceOwner = liveOwner(explosiveEntityOwners, source.getUniqueId());
            if (sourceOwner != null) return sourceOwner;
            Player player = playerDamager(source);
            if (player != null) return timedOwner(player, 20L);
        }
        return ownerAtTntBlockOrigin(tnt.getLocation());
    }

    // return the stored UUID after logout if a chained blast still needs attribution. Player objects are transient; the explosive chain is not, and I am not losing its history.
    private TimedPlayerOwner ownerForExplosiveEntity(Entity entity) {
        if (entity == null) return null;
        if (entity instanceof TNTPrimed tnt) return ownerForTnt(tnt);
        TimedPlayerOwner remembered = liveOwner(explosiveEntityOwners, entity.getUniqueId());
        if (remembered != null) return remembered;
        Player owner = playerDamager(entity);
        return owner == null ? null : timedOwner(owner, 20L);
    }

    private void rememberExplosion(UUID ownerId, Location location, List<Block> affectedBlocks) {
        if (ownerId == null || location == null || location.getWorld() == null) return;
        // block-drop yield is not blast radius; use a short attribution window and a conservative fixed damage radius. I keep the evidence window short because old block changes make terrible witnesses.
        long expiresAt = System.currentTimeMillis() + 1_500L;
        double radius = 8.0;
        recentAttributedExplosions.add(new AttributedExplosion(ownerId, location.getWorld().getUID(),
                location.getX(), location.getY(), location.getZ(), radius, expiresAt));
        TimedPlayerOwner chainOwner = new TimedPlayerOwner(ownerId, System.currentTimeMillis()
                + Math.max(30L, plugin.getConfig().getLong("combat.explosive-attribution-block-seconds", 1_200L)) * 1_000L);
        for (Block block : affectedBlocks) {
            if (isTrackedExplosiveBlock(block.getType())) explosiveBlockOwners.put(blockOrigin(block), chainOwner);
        }
    }

    private UUID attributedExplosionOwner(Location victimLocation) {
        if (victimLocation == null || victimLocation.getWorld() == null) return null;
        long now = System.currentTimeMillis();
        recentAttributedExplosions.removeIf(explosion -> explosion.expiresAt() <= now);
        AttributedExplosion nearest = null;
        double bestDistance = Double.MAX_VALUE;
        for (AttributedExplosion explosion : recentAttributedExplosions) {
            if (!explosion.worldId().equals(victimLocation.getWorld().getUID())) continue;
            double dx = explosion.x() - victimLocation.getX();
            double dy = explosion.y() - victimLocation.getY();
            double dz = explosion.z() - victimLocation.getZ();
            double distance = dx * dx + dy * dy + dz * dz;
            if (distance <= explosion.radius() * explosion.radius() && distance < bestDistance) {
                nearest = explosion;
                bestDistance = distance;
            }
        }
        return nearest == null ? null : nearest.playerId();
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
        // intercept /heal and /feed even outside combat so their persistent cooldowns cannot be bypassed through EssentialsX. I am not letting an alternate command alias turn the cooldown into a decorative suggestion.
        if (root.equals("heal") || root.equals("feed")) {
            handleRecoveryCommand(event, root, parts.length);
            return;
        }
        Player player = event.getPlayer();
        // each new command invalidates an unused marker; MOD+ /tp gets a short marker for its matching teleport event only. one marker, one event; I do not leave spare keys lying around.
        pendingStaffTpUntil.remove(player.getUniqueId());
        if (!isCombatTagged(player)) return;
        if (root.equals("tp") && parts.length > 1 && player.hasPermission("essentials.tp")) {
            // bare /tp help cannot arm the one-use bypass; a teleport argument is required. this compatibility marker stays until older player records have crossed the new parser; removing it early would strand them.
            pendingStaffTpUntil.put(player.getUniqueId(), System.currentTimeMillis() + 8_000L);
            return;
        }
        List<String> blocked = plugin.getConfig().getStringList("combat.blocked-teleport-commands");
        if (blocked.stream().map(value -> value.toLowerCase(Locale.ROOT)).anyMatch(root::equals)) {
            event.setCancelled(true);
            MiniMessageText.send(event.getPlayer(), "<red>You cannot use teleport commands while in Combat Mode.");
        }
    }

    private void handleRecoveryCommand(PlayerCommandPreprocessEvent event, String command, int tokenCount) {
        Player player = event.getPlayer();
        String permission = "essentials." + command;
        if (!player.hasPermission(permission)) return; // let EssentialsX issue its normal permission denial to unentitled ranks. I leave the provider's own denial intact rather than inventing a second, contradictory answer.
        event.setCancelled(true);
        if (tokenCount != 1) {
            MiniMessageText.send(player, "<red>You can only use /" + command + " on yourself.");
            return;
        }
        if (isCombatTagged(player) || isInDangerZone(player.getLocation())) {
            MiniMessageText.send(player, "<red>You cannot use /" + command + " during Combat Mode or inside a Danger Zone.");
            return;
        }
        // the MOD+, Bukkit OPs, and explicit EssentialsX cooldown-bypass holders skip AzzamCore's own timer too. I mirror the actual bypass policy instead of maintaining a second staff folklore list.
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
                MiniMessageText.send(player, "<red>/" + command + " is on cooldown for " + formatDuration(until - now) + ".");
                return;
            }
            data.set(cooldownPath, now + cooldownSeconds * 1_000L);
            if (!saveQuietly("Could not persist premium /" + command + " cooldown")) {
                data.set(cooldownPath, until);
                MiniMessageText.send(player, "<red>Your recovery cooldown could not be saved. Try again later.");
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
        MiniMessageText.send(player, "<green>" + (command.equals("heal") ? "You have been healed." : "Your hunger has been restored.")
                + (bypassCooldown ? "<gray> Your rank has no recovery cooldown." :
                "<gray> Next use in " + formatDuration(cooldownSeconds * 1_000L) + "."));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCombatTeleport(PlayerTeleportEvent event) {
        // only the synchronous, DEV-authorized teleport into the active Danger Zone bypasses the normal combat teleport lock. this exception is narrow by design; I am not opening a scenic route around combat rules.
        UUID adminTeleportPlayer = dangerZoneAdminTeleport.get();
        if (adminTeleportPlayer != null && adminTeleportPlayer.equals(event.getPlayer().getUniqueId())) return;
        // only the pending Essentials /tp command from a player with essentials.tp bypasses combat teleport cancellation. the pending command and event must belong to the same player; proximity is not an invitation to borrow somebody else's exception.
        UUID playerId = event.getPlayer().getUniqueId();
        Long staffTpExpiry = pendingStaffTpUntil.remove(playerId);
        // only a Bukkit COMMAND teleport may consume the MOD+ /tp exception. a portal or plugin teleport cannot spend somebody else's command privilege; I keep the cause check exact.
        if (staffTpExpiry != null && staffTpExpiry >= System.currentTimeMillis()
                && event.getCause() == PlayerTeleportEvent.TeleportCause.COMMAND
                && event.getPlayer().hasPermission("essentials.tp")) return;
        if (!plugin.getConfig().getBoolean("combat.enabled", true) || !isCombatTagged(event.getPlayer())) return;
        // teleport escapes stay disabled by default, including portals; servers may opt in through configuration. surprise exits are a rotten way to discover a setting was enabled; I want the escape hatch deliberate, not accidental.
        boolean allowPortals = plugin.getConfig().getBoolean("combat.allow-natural-portals-during-combat", false);
        PlayerTeleportEvent.TeleportCause cause = event.getCause();
        boolean portal = cause == PlayerTeleportEvent.TeleportCause.NETHER_PORTAL
                || cause == PlayerTeleportEvent.TeleportCause.END_PORTAL
                || cause == PlayerTeleportEvent.TeleportCause.END_GATEWAY;
        if (!(allowPortals && portal)) {
            event.setCancelled(true);
            MiniMessageText.send(event.getPlayer(), "<red>Teleportation is blocked while you are in Combat Mode.");
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (plugin.getConfig().getBoolean("combat.enabled", true) && isCombatTagged(player)) applyCombatLogoutPenalty(player);
        combatUntil.remove(player.getUniqueId());
        pendingStaffTpUntil.remove(player.getUniqueId());
        pendingPassiveDisable.remove(player.getUniqueId());
        pendingDeathProtectionDisable.remove(player.getUniqueId());
        actionBarPlayers.remove(player.getUniqueId());
        removeBossBar(player.getUniqueId());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        // combat tags never survive reconnect; quit penalties and the additive /passive cooldown are stored instead. I persist the consequences that matter and let the temporary tag expire with the session.
        combatUntil.remove(event.getPlayer().getUniqueId());
        Player player = event.getPlayer();
        long cooldownUntil = data.getLong(playerBase(player.getUniqueId()) + ".passive-cooldown-until", 0L);
        if (cooldownUntil > System.currentTimeMillis()) {
            MiniMessageText.send(player, "<red>Your passive-mode cooldown has " + formatDuration(cooldownUntil - System.currentTimeMillis()) + " remaining.");
        }
        long deathUntil = data.getLong(playerBase(player.getUniqueId()) + ".death-protection-until", 0L);
        if (deathUntil > System.currentTimeMillis()) {
            MiniMessageText.send(player, "<green>Post-death protection is active for " + formatDuration(deathUntil - System.currentTimeMillis())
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
        // cumulative cooldown extension is overflow-safe and never capped by a hidden maximum. saturating at the numeric boundary is boring; wrapping a long cooldown into an instant pardon would be spectacularly fucked.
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
        // a death ends the victim's active combat tag; their separate five-minute post-death protection starts below. the tag must expire for real; a ghost cooldown is bullshit.
        combatUntil.remove(victim.getUniqueId());
        pendingPassiveDisable.remove(victim.getUniqueId());
        pendingDeathProtectionDisable.remove(victim.getUniqueId());
        if (killer == null) return;
        // keep death protection independent from voluntary passive mode; /passive cannot discard it. merging these timers would make an ugly state machine with enough edge cases to pmo for a week.
        long protection = Math.max(0L, plugin.getConfig().getLong("combat.passive.death-protection-seconds", 300L));
        data.set(playerBase(victim.getUniqueId()) + ".death-protection-until", System.currentTimeMillis() + protection * 1_000L);
        boolean withdrawnForDeathNote = false;
        long uncommittedDeathNoteAmount = 0L;
        try {
            long cash = Math.max(0L, (long) Math.floor(economy.balance(victim)));
            long configuredMaximum = Math.max(0L, plugin.getConfig().getLong("combat.death-cash-drop-maximum", 500L));
            long scaleThreshold = Math.max(0L, plugin.getConfig().getLong("combat.death-cash-drop-scale-threshold", 1_000L));
            double scalePercent = plugin.getConfig().getDouble("combat.death-cash-drop-scale-percent", 10.0);
            long hardMaximum = Math.max(0L, plugin.getConfig().getLong("combat.death-cash-drop-hard-maximum", 5_000L));
            // drops become exactly 10% of held cash above Rp 1.000, with an absolute Rp 5.000 ceiling. a clean transaction is dull, and that is exactly the point.
            long maximumDrop = CombatPolicyMath.deathCashDropCeiling(cash, configuredMaximum, scaleThreshold, scalePercent, hardMaximum);
            if (maximumDrop > 0) {
                long amount = ThreadLocalRandom.current().nextLong(1L, maximumDrop + 1L);
                if (economy.withdraw(victim, amount)) {
                    withdrawnForDeathNote = true;
                    uncommittedDeathNoteAmount = amount;
                    ItemStack note = createCashNote(amount);
                    if (note != null) {
                        event.getDrops().add(note);
                        withdrawnForDeathNote = false; // the voucher is now committed to the death drops. at this point the drop owns the item; I do not also leave a live copy in inventory.
                        uncommittedDeathNoteAmount = 0L;
                    } else {
                        refundFailedVoucherWithdrawal(victim, amount, "PvP death cash-note creation");
                        withdrawnForDeathNote = false;
                        uncommittedDeathNoteAmount = 0L;
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            // refund withdrawn cash if item creation fails before the voucher enters the death drops. Inventory callbacks are not synchronous promises; I keep the debit recoverable until the entity actually exists.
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
        // an enchantment glint distinguishes cash vouchers without changing their material. The old item format is a crock, but players already own it; I migrate it rather than deleting their property.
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
            // commit the withdrawal only after Bukkit creates the physical voucher drop. the item has to exist before the debit becomes final; I do not accept promises from a failed world spawn.
            player.getWorld().dropItemNaturally(player.getLocation(), note);
            withdrawn = false;
            MiniMessageText.send(player, "<green>Dropped " + RupiahFormatter.format(amount) + " as a cash voucher.");
            return true;
        } catch (ReflectiveOperationException | RuntimeException error) {
            // failures before the item is dropped return the exact cash amount instead of silently destroying it. nobody should need a forensic accountant to explain a two-decimal balance.
            if (withdrawn) refundFailedVoucherWithdrawal(player, amount, "/dropcash exception");
            plugin.getLogger().warning("/dropcash failed for " + player.getUniqueId() + ": " + error.getMessage());
            return false;
        }
    }

    // a shared refund path protects both manual and death-generated vouchers if their item cannot be created or dropped. duplicate serials would turn a boring refund into an inventory-security nightmare.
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
                MiniMessageText.send(event.getPlayer(), "<red>This cash note is invalid or has already been redeemed.");
                return;
            }
            data.set(base + ".redeemed", true);
            if (!saveQuietly("Could not mark unique cash note redeemed")) {
                data.set(base + ".redeemed", false);
                MiniMessageText.send(event.getPlayer(), "<red>The cash note could not be redeemed. Try again later.");
                return;
            }
            try {
                // cash-note proceeds are an exact player-to-player transfer; cash-cap overflow is preserved, not income-taxed. letting the excess vanish would be accounting malpractice.
                if (!economy.depositBankWithdrawal(event.getPlayer(), savedAmount)) {
                    data.set(base + ".redeemed", false);
                    saveQuietly("Could not roll back failed cash-note redemption");
                    MiniMessageText.send(event.getPlayer(), "<red>Your cash note could not be credited. Keep it and contact staff.");
                    return;
                }
                item.setAmount(item.getAmount() - 1);
                MiniMessageText.send(event.getPlayer(), "<green>Redeemed " + RupiahFormatter.format(savedAmount) + " from your cash voucher.");
            } catch (ReflectiveOperationException error) {
                data.set(base + ".redeemed", false);
                saveQuietly("Could not roll back exceptional cash-note redemption");
                plugin.getLogger().warning("Cash note redemption failed: " + error.getMessage());
            }
        }
    }

    private void tick() {
        long now = System.currentTimeMillis();
        // prune short-lived combat attribution markers so old placed explosives cannot leak memory or tag future deaths. stale blame entries are memory leaks with a grudge; I clear them when their evidence window closes.
        explosiveBlockOwners.values().removeIf(owner -> owner.expiresAt() <= now);
        // also expire brief button/lever interaction markers if no TNTPrimeEvent consumes them. an unused click should not haunt the next explosion; that would be a very stupid witness.
        recentBlockInteractions.values().removeIf(owner -> owner.expiresAt() <= now);
        explosiveEntityOwners.values().removeIf(owner -> owner.expiresAt() <= now);
        primedTntOwners.values().removeIf(owner -> owner.expiresAt() <= now);
        recentAttributedExplosions.removeIf(explosion -> explosion.expiresAt() <= now);
        pendingStaffTpUntil.values().removeIf(expiry -> expiry <= now);
        if (!plugin.getConfig().getBoolean("combat.enabled", true)) {
            combatUntil.clear();
            if (dangerActive) stopDangerZone(false);
            for (UUID id : new ArrayList<>(visibleBars.keySet())) removeBossBar(id);
            return;
        }
        if (!dangerActive && now >= nextDangerAt && plugin.getConfig().getBoolean("combat.danger-zone.enabled", true)) startDangerZone(false);
        if (dangerActive && now >= dangerEndsAt) stopDangerZone(false);

        for (Player player : Bukkit.getOnlinePlayers()) {
            // natural passive expiry starts its cooldown even if the player never runs /passive again. a timer that survives its owner is just a haunted scoreboard entry.
            expireVoluntaryPassive(player, now);
            long combatEnd;
            synchronized (this) { combatEnd = combatUntil.getOrDefault(player.getUniqueId(), 0L); }
            if (combatEnd <= now) {
                synchronized (this) { combatUntil.remove(player.getUniqueId()); }
                long passiveEnd = passiveEnd(player.getUniqueId());
                if (passiveEnd > now && !isInDangerZone(player.getLocation())) {
                    boolean permanentPassive = data.getBoolean(playerBase(player.getUniqueId()) + ".passive-permanent", false);
                    // permanent MOD+ passive protection receives a stable label instead of an overflowing Long.MAX_VALUE countdown.
                    // the separate 10-tick action-bar refresher owns this label to prevent gaps between sends.
                }
            }
            updateDangerBar(player, now);
        }
    }

    /** Keeps the highest-priority active state visible until its own timer ends. */
    private void refreshActionBars() {
        // refresh active states every 10 ticks and clear only AzzamCore's own last bar when its timer expires.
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
                // clear the stale AzzamCore timer on its first refresh after passive/combat/danger has ended. i would rather be strict here than explain a combat lock that outlived its owner.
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
                // read the Danger Zone bossbar title from config.yml so staff can customize the event UI.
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
        String prefix = plugin.getConfig().getString("messages.action-prefixes.security", "<white>[<white>AzzamSecurity<white>] <reset>");
        // the configurable Danger Zone announcement is parsed as MiniMessage before broadcast. configuration accepts MiniMessage, so malformed tags need a safe rendering path instead of a server-wide faceplant;
        String message = prefix + plugin.getConfig().getString("combat.danger-zone.announcement", "A Danger Zone has appeared somewhere in the world! PvP is forced inside it.");
        Bukkit.broadcast(MiniMessageText.parse(message));
        plugin.getLogger().info("Danger Zone started in " + dangerWorld + " (coordinates hidden from players; half-size=" + radius + ").");
        return true;
    }

    public synchronized void stopDangerZone(boolean manual) {
        if (!dangerActive) return;
        dangerActive = false;
        dangerEndsAt = 0L;
        for (UUID id : new ArrayList<>(visibleBars.keySet())) removeBossBar(id);
        if (manual) {
            String prefix = plugin.getConfig().getString("messages.action-prefixes.security", "<white>[<white>AzzamSecurity<white>] <reset>");
            Bukkit.broadcast(MiniMessageText.parse(prefix + "The active Danger Zone has been closed by staff."));
        }
        plugin.getLogger().info("Danger Zone ended.");
    }

    public synchronized String dangerZoneStatus() {
        if (!dangerActive) return "Danger Zone inactive. Next automatic start in " + formatDuration(Math.max(0L, nextDangerAt - System.currentTimeMillis())) + ".";
        return "Danger Zone active in " + dangerWorld + " (coordinates hidden); ends in " + formatDuration(Math.max(0L, dangerEndsAt - System.currentTimeMillis())) + ".";
    }

    // expose exact active X/Z boundaries only to the already permission-checked admin command; the zone remains hidden from public announcements.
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

    // send the authorized player to the current zone center and narrowly bypass only this teleport's combat-tag cancellation.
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
        // refresh a danger-zone bossbar as soon as the player crosses the square boundary.
        if (event.getFrom().getBlockX() != event.getTo().getBlockX()
                || event.getFrom().getBlockZ() != event.getTo().getBlockZ()
                || event.getFrom().getWorld() != event.getTo().getWorld()) updateDangerBar(event.getPlayer(), System.currentTimeMillis());
    }

    private Player playerDamager(Entity damager) {
        if (damager instanceof Player player) return player;
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player player) return player;
        // player-thrown lingering potions retain their owner through the resulting area-effect cloud.
        if (damager instanceof AreaEffectCloud cloud && cloud.getSource() instanceof Player player) return player;
        if (damager instanceof TNTPrimed tnt) {
            Entity source = tnt.getSource();
            if (source != null && source != damager) {
                Player directSource = playerDamager(source);
                if (directSource != null) return directSource;
            }
            TimedPlayerOwner owner = liveOwner(primedTntOwners, tnt.getUniqueId());
            return owner == null ? null : Bukkit.getPlayer(owner.playerId());
        }
        // player-placed/endangered explosive entities retain placer or last-hit attribution for direct blast damage. Bukkit event ordering is a nasty little maze; guessing here is fucking bullshit, and the wrong player gets blamed for an explosion they never caused.
        TimedPlayerOwner explosiveOwner = liveOwner(explosiveEntityOwners, damager.getUniqueId());
        if (explosiveOwner != null) return Bukkit.getPlayer(explosiveOwner.playerId());
        // owner-controlled tameables count as player-caused damage rather than environmental damage.
        if (damager instanceof Tameable tameable && tameable.getOwner() instanceof Player owner) return owner;
        return null;
    }

    private boolean saveQuietly(String context) {
        try { store.save(data); return true; }
        catch (IOException error) { plugin.getLogger().severe(context + ": " + error.getMessage()); return false; }
    }

    private static String playerBase(UUID playerId) { return "players." + playerId; }
    private static String formatDuration(long millis) {
        // subtract-before-divide avoids overflow for permanent passive timestamps near Long.MAX_VALUE. signed arithmetic could wrap a perfectly valid permanent deadline into a bogus short expiry; I am not letting one overflow turn a permanent passive timer into a three-second countdown.
        long seconds = millis <= 0L ? 0L : 1L + ((millis - 1L) / 1_000L);
        long minutes = seconds / 60L;
        long remainder = seconds % 60L;
        return minutes > 0 ? minutes + "m " + remainder + "s" : remainder + "s";
    }
}

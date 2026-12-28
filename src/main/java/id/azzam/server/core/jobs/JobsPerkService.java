package id.azzam.server.core.jobs;

import id.azzam.server.core.storage.AtomicYamlStore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.data.Ageable;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Item;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Optional Jobs Reborn level-up bridge. It uses reflection so Jobs remains a soft integration. */
public final class JobsPerkService implements org.bukkit.event.Listener {
    private final JavaPlugin plugin;
    private final AtomicYamlStore store;
    private final YamlConfiguration data;
    private volatile boolean hooked;

    public JobsPerkService(JavaPlugin plugin, AtomicYamlStore store) throws IOException {
        this.plugin = plugin;
        this.store = store;
        this.data = store.load();
    }

    public void start() {
        // Changed: allow owners to disable only the perk bridge without disabling the Jobs Reborn economy/XP plugin.
        if (!plugin.getConfig().getBoolean("jobs-perks.enabled", true)) {
            plugin.getLogger().info("Jobs Reborn level perks are disabled by configuration.");
            return;
        }
        Bukkit.getPluginManager().registerEvents(this, plugin);
        // Changed: Jobs is loadbefore AzzamCore for the Vault bridge, so hook its API one tick after enable.
        Bukkit.getScheduler().runTaskLater(plugin, this::registerJobsLevelEvent, 1L);
    }

    private void registerJobsLevelEvent() {
        Plugin jobs = Bukkit.getPluginManager().getPlugin("Jobs");
        if (jobs == null || !jobs.isEnabled()) {
            plugin.getLogger().info("Jobs Reborn was not detected; job-level perks are dormant until Jobs is installed.");
            return;
        }
        try {
            ClassLoader jobsLoader = jobs.getClass().getClassLoader();
            Class<?> eventClass = Class.forName("com.gamingmesh.jobs.api.JobsLevelUpEvent", true, jobsLoader);
            Class<? extends Event> typedEvent = eventClass.asSubclass(Event.class);
            Bukkit.getPluginManager().registerEvent(typedEvent, this, EventPriority.MONITOR,
                    (listener, event) -> onJobsLevelUp(event), plugin, true);
            hooked = true;
            plugin.getLogger().info("Jobs Reborn level-up perks enabled through JobsLevelUpEvent.");
        } catch (ReflectiveOperationException | LinkageError | IllegalArgumentException error) {
            plugin.getLogger().warning("Jobs Reborn is installed, but its level-up API could not be hooked. Perks remain disabled: " + error.getMessage());
        }
    }

    private void onJobsLevelUp(Event event) {
        try {
            // Changed: JobsLevelUpEvent.getPlayer() returns JobsPlayer; its getPlayer() returns the live Bukkit player.
            Object jobsPlayer = event.getClass().getMethod("getPlayer").invoke(event);
            if (jobsPlayer == null) return;
            Object rawPlayer = jobsPlayer.getClass().getMethod("getPlayer").invoke(jobsPlayer);
            Object rawJob = event.getClass().getMethod("getJob").invoke(event);
            int level = ((Number) event.getClass().getMethod("getLevel").invoke(event)).intValue();
            if (!(rawPlayer instanceof Player player) || rawJob == null || level < 1) return;
            String jobName = String.valueOf(rawJob.getClass().getMethod("getName").invoke(rawJob));
            String category = categoryFor(jobName);
            int tier = JobsPerkMath.tierFor(level);
            if (tier < 1) return;
            String path = "players." + player.getUniqueId() + ".jobs." + safeKey(jobName);
            synchronized (this) {
                int oldTier = data.getInt(path + ".perk-tier", 0);
                if (tier <= oldTier) return;
                data.set(path + ".perk-tier", tier);
                data.set(path + ".last-level", level);
                data.set(path + ".category", category);
                try {
                    store.save(data);
                } catch (IOException error) {
                    data.set(path + ".perk-tier", oldTier);
                    plugin.getLogger().severe("Could not persist Jobs perk for " + player.getUniqueId() + ": " + error.getMessage());
                    return;
                }
            }
            player.sendMessage(Component.text("✦ JOB PERK UNLOCKED  ", NamedTextColor.GOLD)
                    .append(Component.text(displayCategory(category), NamedTextColor.AQUA))
                    .append(Component.text(" · " + tier + "% perk strength at " + jobName + " level " + level, NamedTextColor.GRAY)));
        } catch (ReflectiveOperationException | ClassCastException error) {
            plugin.getLogger().warning("Could not read a Jobs Reborn level-up event: " + error.getMessage());
        }
    }

    public synchronized int tier(UUID playerId, String category) {
        int highest = 0;
        String root = "players." + playerId + ".jobs";
        if (!data.isConfigurationSection(root)) return 0;
        for (String job : data.getConfigurationSection(root).getKeys(false)) {
            String jobPath = root + "." + job;
            if (category.equals(data.getString(jobPath + ".category", ""))) {
                highest = Math.max(highest, data.getInt(jobPath + ".perk-tier", 0));
            }
        }
        return Math.max(0, Math.min(4, highest));
    }

    @org.bukkit.event.EventHandler(ignoreCancelled = true)
    public void onToolWear(PlayerItemDamageEvent event) {
        String material = event.getItem().getType().name();
        String category = material.endsWith("_PICKAXE") ? "mining"
                : material.endsWith("_AXE") ? "woodcutting"
                : material.endsWith("_SHOVEL") ? "digging" : "utility";
        // Changed: job perks preserve tool durability at a small 1-4% rate, without changing tool strength.
        if (ThreadLocalRandom.current().nextInt(100) < tier(event.getPlayer().getUniqueId(), category)) event.setCancelled(true);
    }

    @org.bukkit.event.EventHandler(ignoreCancelled = true)
    public void onCombatDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player) || !(event.getEntity() instanceof Monster)) return;
        // Changed: Hunter/Warrior level perks add only 1-4% damage against hostile mobs, never against players.
        int tier = JobsPerkMath.percentForTier(tier(player.getUniqueId(), "combat"));
        if (tier > 0) event.setDamage(event.getDamage() * (1.0 + tier / 100.0));
    }

    @org.bukkit.event.EventHandler(ignoreCancelled = true)
    public void onCropDrop(BlockDropItemEvent event) {
        Player player = event.getPlayer();
        if (player == null || !(event.getBlockState().getBlockData() instanceof Ageable ageable)
                || ageable.getAge() < ageable.getMaximumAge()) return;
        int tier = JobsPerkMath.percentForTier(tier(player.getUniqueId(), "farming"));
        if (tier < 1 || ThreadLocalRandom.current().nextInt(100) >= tier) return;
        Material bonus = switch (event.getBlockState().getType()) {
            case WHEAT -> Material.WHEAT;
            case CARROTS -> Material.CARROT;
            case POTATOES -> Material.POTATO;
            case BEETROOTS -> Material.BEETROOT;
            default -> null;
        };
        if (bonus != null) {
            // Changed: the farm perk has a capped, low-probability +1 mature crop drop; it does not alter block XP.
            event.getBlock().getWorld().dropItemNaturally(event.getBlock().getLocation(), new ItemStack(bonus));
        }
    }

    @org.bukkit.event.EventHandler(ignoreCancelled = true)
    public void onFishing(PlayerFishEvent event) {
        if (event.getState() != PlayerFishEvent.State.CAUGHT_FISH || !(event.getCaught() instanceof Item caught)) return;
        int tier = JobsPerkMath.percentForTier(tier(event.getPlayer().getUniqueId(), "fishing"));
        if (tier > 0 && ThreadLocalRandom.current().nextInt(100) < tier) {
            // Changed: Fisher perks occasionally add one extra caught item rather than modifying the job's money payout.
            ItemStack stack = caught.getItemStack();
            stack.setAmount(Math.min(stack.getMaxStackSize(), stack.getAmount() + 1));
            caught.setItemStack(stack);
        }
    }

    public boolean isHooked() { return hooked; }

    // Changed: provide a safe disable-time flush even though each successful level-up is already saved immediately.
    public synchronized void saveNow() {
        try {
            store.save(data);
        } catch (IOException error) {
            plugin.getLogger().severe("Could not flush Jobs perk progress: " + error.getMessage());
        }
    }

    private static String categoryFor(String jobName) {
        String value = jobName.toLowerCase(Locale.ROOT);
        if (value.contains("mine") || value.contains("miner")) return "mining";
        if (value.contains("dig") || value.contains("excavat")) return "digging";
        if (value.contains("wood") || value.contains("lumber") || value.contains("log")) return "woodcutting";
        if (value.contains("hunt") || value.contains("warrior") || value.contains("fight") || value.contains("ranger") || value.contains("assassin")) return "combat";
        if (value.contains("farm") || value.contains("ranch") || value.contains("breed")) return "farming";
        if (value.contains("fish") || value.contains("angler")) return "fishing";
        return "utility";
    }

    private static String safeKey(String value) { return value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_"); }
    private static String displayCategory(String category) {
        return switch (category) {
            case "mining" -> "Deep Delver";
            case "digging" -> "Earth Shaper";
            case "woodcutting" -> "Timber's Grace";
            case "combat" -> "Hunter's Instinct";
            case "farming" -> "Bountiful Harvest";
            case "fishing" -> "Angler's Fortune";
            default -> "Steady Hand";
        };
    }
}

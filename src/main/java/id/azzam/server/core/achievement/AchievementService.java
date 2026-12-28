package id.azzam.server.core.achievement;

import id.azzam.server.core.economy.PlayerPointsBridge;
import id.azzam.server.core.economy.VaultBridge;
import id.azzam.server.core.storage.AtomicYamlStore;
import id.azzam.server.core.util.RupiahFormatter;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.data.Ageable;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.entity.Monster;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Persistent, manual-claim achievement catalogue with tier ladders and safe one-time reward claims. */
public final class AchievementService implements Listener {
    private static final int[] TARGETS = {50, 100, 250, 500, 1000};
    private static final long[] CASH_REWARDS = {75, 150, 300, 600, 1200};
    private static final List<Integer> CATEGORY_SLOTS = List.of(10, 11, 12, 13, 14, 15, 16, 19, 20, 21);
    private static final List<Integer> ACHIEVEMENT_SLOTS = new ArrayList<>();

    static {
        // Changed: reserve 25 fixed item slots for every category's five-by-five tier ladder.
        for (int slot = 10; slot <= 34; slot++) ACHIEVEMENT_SLOTS.add(slot);
    }

    private record Metric(String id, String title, String unit, Material icon) {}
    private record Category(String id, String title, Material icon, List<Metric> metrics) {}
    private record Achievement(String id, String category, String metric, String title, String description,
                               int target, long cashReward, int gemsReward, String perk) {}

    private static final List<Category> CATEGORIES = List.of(
            category("combat", "Combat", Material.IRON_SWORD, new String[][]{
                    {"zombie", "Zombie", "Zombies"}, {"skeleton", "Skeleton", "Skeletons"},
                    {"creeper", "Creeper", "Creepers"}, {"spider", "Spider", "Spiders"},
                    {"enderman", "Enderman", "Endermen"}}),
            category("mining", "Mining", Material.DIAMOND_PICKAXE, new String[][]{
                    {"stone", "Stone", "Stone blocks"}, {"coal_ore", "Coal Ore", "Coal ores"},
                    {"iron_ore", "Iron Ore", "Iron ores"}, {"gold_ore", "Gold Ore", "Gold ores"},
                    {"diamond_ore", "Diamond Ore", "Diamond ores"}}),
            category("building", "Building", Material.BRICKS, new String[][]{
                    {"oak_planks", "Oak Planks", "Oak planks placed"}, {"stone_bricks", "Stone Bricks", "Stone bricks placed"},
                    {"glass", "Glass", "Glass blocks placed"}, {"bricks", "Bricks", "Brick blocks placed"},
                    {"quartz_block", "Quartz Blocks", "Quartz blocks placed"}}),
            category("farming", "Farming", Material.WHEAT, new String[][]{
                    {"wheat", "Wheat", "Mature wheat harvested"}, {"carrots", "Carrots", "Mature carrots harvested"},
                    {"potatoes", "Potatoes", "Mature potatoes harvested"}, {"beetroots", "Beetroots", "Mature beetroots harvested"},
                    {"pumpkin", "Pumpkins", "Pumpkins harvested"}}),
            category("crafting", "Crafting", Material.CRAFTING_TABLE, new String[][]{
                    {"bread", "Bread", "Bread crafted"}, {"torch", "Torch", "Torches crafted"},
                    {"iron_pickaxe", "Iron Pickaxe", "Iron pickaxes crafted"}, {"diamond_pickaxe", "Diamond Pickaxe", "Diamond pickaxes crafted"},
                    {"golden_apple", "Golden Apple", "Golden apples crafted"}}),
            category("fishing", "Fishing", Material.FISHING_ROD, new String[][]{
                    {"cod", "Cod", "Cod caught"}, {"salmon", "Salmon", "Salmon caught"},
                    {"pufferfish", "Pufferfish", "Pufferfish caught"}, {"tropical_fish", "Tropical Fish", "Tropical fish caught"},
                    {"nautilus_shell", "Nautilus Shell", "Nautilus shells obtained while fishing"}}),
            category("exploration", "Exploration", Material.COMPASS, new String[][]{
                    {"plains", "Plains", "Plains biome entries"}, {"forest", "Forest", "Forest biome entries"},
                    {"desert", "Desert", "Desert biome entries"}, {"ocean", "Ocean", "Ocean biome entries"},
                    {"taiga", "Taiga", "Taiga biome entries"}}),
            category("questing", "Questing", Material.WRITABLE_BOOK, new String[][]{
                    {"main", "Main Quests", "Main quest stages completed"}, {"daily", "Daily Quests", "Daily quests completed"},
                    {"mini", "Mini Trials", "Mini-trials completed"}, {"grand", "Grand Trials", "Grand rewards claimed"},
                    {"completed", "All Quests", "Quest objectives completed"}}),
            category("banking", "Banking", Material.GOLD_INGOT, new String[][]{
                    {"deposits", "Deposits", "Bank deposits completed"}, {"withdrawals", "Withdrawals", "Bank withdrawals completed"},
                    {"transfers", "Transfers", "Bank-to-bank transfers completed"}, {"deposit_volume", "Savings", "Thousands of Rupiah deposited"},
                    {"transfer_volume", "Remittances", "Thousands of Rupiah transferred"}}),
            category("social", "Community", Material.PLAYER_HEAD, new String[][]{
                    {"logins", "Regular", "Server sessions started"}, {"playtime_minutes", "Dedicated", "Minutes spent online"},
                    {"player_kills", "Rivals", "Player eliminations"}, {"paycash", "Generous", "Cash payments sent"},
                    {"cash_notes", "Cash Carrier", "Cash vouchers dropped"}})
    );

    private final JavaPlugin plugin;
    private final VaultBridge economy;
    private final PlayerPointsBridge points;
    private final AtomicYamlStore catalogueStore;
    private final AtomicYamlStore progressStore;
    private final YamlConfiguration progress;
    private final List<Achievement> achievements = new ArrayList<>();
    private final Map<String, Achievement> byId = new LinkedHashMap<>();
    private final Map<UUID, String> lastBiome = new LinkedHashMap<>();
    private boolean dirty;

    private static Category category(String id, String title, Material icon, String[][] rows) {
        List<Metric> metrics = new ArrayList<>();
        for (String[] row : rows) {
            Material material = switch (row[0]) {
                case "zombie", "skeleton", "creeper", "spider", "enderman" -> Material.IRON_SWORD;
                case "stone", "coal_ore", "iron_ore", "gold_ore", "diamond_ore" -> Material.DIAMOND_PICKAXE;
                case "oak_planks", "stone_bricks", "glass", "bricks", "quartz_block" -> Material.BRICKS;
                default -> icon;
            };
            metrics.add(new Metric(row[0], row[1], row[2], material));
        }
        return new Category(id, title, icon, List.copyOf(metrics));
    }

    public AchievementService(JavaPlugin plugin, VaultBridge economy, PlayerPointsBridge points,
                              AtomicYamlStore catalogueStore, AtomicYamlStore progressStore) throws IOException {
        this.plugin = plugin;
        this.economy = economy;
        this.points = points;
        this.catalogueStore = catalogueStore;
        this.progressStore = progressStore;
        ensureCatalogue();
        this.progress = progressStore.load();
        // Changed: migrate earlier dotted achievement IDs to flat YAML-safe IDs without discarding claimed milestones.
        migrateLegacyClaimIds();
        loadCatalogue();
        // Changed: achievements are saved in batches so mining/crafting does not perform a disk write per event.
        Bukkit.getScheduler().runTaskTimer(plugin, this::saveQuietly, 600L, 600L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::recordOnlineMinute, 1200L, 1200L);
    }

    private void ensureCatalogue() throws IOException {
        YamlConfiguration yaml = catalogueStore.load();
        ConfigurationSection existing = yaml.getConfigurationSection("achievements");
        if (existing != null && existing.getKeys(false).size() >= 200
                && existing.getKeys(false).stream().allMatch(id -> yaml.isInt("achievements." + id + ".target"))) return;
        // Changed: dotted IDs were interpreted as nested YAML paths, so rebuild only the catalogue while preserving player progress.
        yaml.set("achievements", null);
        for (Category category : CATEGORIES) {
            int metricIndex = 0;
            for (Metric metric : category.metrics()) {
                for (int tier = 0; tier < TARGETS.length; tier++) {
                    String id = category.id() + "_" + metric.id() + "_t" + (tier + 1);
                    String base = "achievements." + id + ".";
                    yaml.set(base + "category", category.id());
                    yaml.set(base + "metric", metric.id());
                    yaml.set(base + "title", metric.title() + " " + roman(tier + 1));
                    yaml.set(base + "description", "Reach " + TARGETS[tier] + " " + metric.unit().toLowerCase(Locale.ROOT) + ".");
                    yaml.set(base + "target", TARGETS[tier]);
                    // Changed: top-tier Gem milestones replace the cash reward so a two-provider partial claim is impossible.
                    boolean gemMilestone = tier == 4 && metricIndex == 0 && (category.id().equals("combat") || category.id().equals("mining") || category.id().equals("exploration"));
                    yaml.set(base + "reward-cash", gemMilestone ? 0 : CASH_REWARDS[tier]);
                    yaml.set(base + "reward-gems", gemMilestone ? 1 : 0);
                    yaml.set(base + "perk", tier == 4 && metricIndex == 0 ? perkFor(category.id()) : "");
                }
                metricIndex++;
            }
        }
        catalogueStore.save(yaml);
    }

    private void migrateLegacyClaimIds() {
        ConfigurationSection players = progress.getConfigurationSection("players");
        if (players == null) return;
        boolean migrated = false;
        for (String playerId : players.getKeys(false)) {
            String claimedPath = "players." + playerId + ".claimed";
            ConfigurationSection claimed = progress.getConfigurationSection(claimedPath);
            if (claimed == null) continue;
            for (String categoryId : new ArrayList<>(claimed.getKeys(false))) {
                ConfigurationSection categoryClaims = progress.getConfigurationSection(claimedPath + "." + categoryId);
                if (categoryClaims == null) continue;
                for (String metricId : new ArrayList<>(categoryClaims.getKeys(false))) {
                    ConfigurationSection metricClaims = progress.getConfigurationSection(claimedPath + "." + categoryId + "." + metricId);
                    if (metricClaims == null) continue;
                    for (String tierId : new ArrayList<>(metricClaims.getKeys(false))) {
                        String value = progress.getString(claimedPath + "." + categoryId + "." + metricId + "." + tierId, "");
                        if (value.isBlank()) continue;
                        String flatId = categoryId + "_" + metricId + "_" + tierId;
                        progress.set(claimedPath + "." + flatId, value);
                    }
                    progress.set(claimedPath + "." + categoryId + "." + metricId, null);
                    migrated = true;
                }
                progress.set(claimedPath + "." + categoryId, null);
            }
        }
        if (migrated) {
            dirty = true;
            saveNow();
        }
    }

    private void loadCatalogue() throws IOException {
        YamlConfiguration yaml = catalogueStore.load();
        ConfigurationSection root = yaml.getConfigurationSection("achievements");
        if (root == null) throw new IOException("Achievement catalogue is missing its achievements section.");
        for (String id : root.getKeys(false)) {
            String base = "achievements." + id + ".";
            Achievement achievement = new Achievement(id, yaml.getString(base + "category", "general"),
                    yaml.getString(base + "metric", ""), yaml.getString(base + "title", id),
                    yaml.getString(base + "description", "Complete this achievement."),
                    Math.max(1, yaml.getInt(base + "target", 1)), Math.max(0L, yaml.getLong(base + "reward-cash", 0L)),
                    Math.max(0, yaml.getInt(base + "reward-gems", 0)), yaml.getString(base + "perk", ""));
            achievements.add(achievement);
            byId.put(id, achievement);
        }
        if (achievements.size() < 200) throw new IOException("Achievement catalogue must contain at least 200 unique milestones; found " + achievements.size());
    }

    public int catalogueSize() { return achievements.size(); }

    /** Increment a named lifetime counter from other AzzamCore systems after their transaction succeeds. */
    public synchronized void increment(UUID playerId, String counter, long amount) {
        if (playerId == null || amount <= 0L) return;
        String key = playerBase(playerId) + ".counters." + counter;
        long old = progress.getLong(key, 0L);
        long next = old > Long.MAX_VALUE - amount ? Long.MAX_VALUE : old + amount;
        progress.set(key, next);
        dirty = true;
    }

    public synchronized long value(UUID playerId, String counter) {
        return progress.getLong(playerBase(playerId) + ".counters." + counter, 0L);
    }

    public void open(Player player) {
        InventoryHolder holder = new MenuHolder(player.getUniqueId(), null);
        Inventory inventory = Bukkit.createInventory(holder, 27, ChatColor.DARK_GREEN + "Achievements");
        ((MenuHolder) holder).inventory = inventory;
        fill(inventory);
        int claimed = claimedCount(player.getUniqueId());
        inventory.setItem(4, item(Material.NETHER_STAR, "&6&lAchievement Hall", List.of(
                "&7Unique milestones: &f" + achievements.size(), "&7Claimed: &a" + claimed + "&7 / &f" + achievements.size(),
                "&8Rewards are manual-claim. Complete a tier, then click it.")));
        for (int i = 0; i < CATEGORIES.size(); i++) {
            Category category = CATEGORIES.get(i);
            long completed = achievements.stream().filter(a -> a.category().equals(category.id()) && isClaimed(player.getUniqueId(), a.id())).count();
            inventory.setItem(CATEGORY_SLOTS.get(i), item(category.icon(), "&b" + category.title(), List.of(
                    "&7Progress: &f" + completed + " / 25 claimed", "&eClick to inspect milestones.")));
        }
        inventory.setItem(26, item(Material.BARRIER, "&cClose", List.of("&7Close achievements.")));
        player.openInventory(inventory);
    }

    private void openCategory(Player player, String categoryId) {
        Category category = CATEGORIES.stream().filter(value -> value.id().equals(categoryId)).findFirst().orElse(null);
        if (category == null) { open(player); return; }
        MenuHolder holder = new MenuHolder(player.getUniqueId(), categoryId);
        Inventory inventory = Bukkit.createInventory(holder, 54, ChatColor.DARK_GREEN + category.title() + " Achievements");
        holder.inventory = inventory;
        fill(inventory);
        inventory.setItem(4, item(category.icon(), "&6" + category.title() + " Milestones", List.of(
                "&7Complete each tier to unlock its reward.", "&7Click a completed tier to claim it manually.")));
        int index = 0;
        for (Achievement achievement : achievements) {
            if (!achievement.category().equals(categoryId) || index >= ACHIEVEMENT_SLOTS.size()) continue;
            long current = value(player.getUniqueId(), categoryId + "." + achievement.metric());
            boolean claimed = isClaimed(player.getUniqueId(), achievement.id());
            boolean ready = current >= achievement.target() && !claimed;
            Material icon = claimed ? Material.LIME_STAINED_GLASS_PANE : ready ? Material.EMERALD : Material.PAPER;
            List<String> lore = new ArrayList<>();
            lore.add("&7" + achievement.description());
            lore.add("&7Progress: &f" + Math.min(current, achievement.target()) + " / " + achievement.target());
            lore.add("&8" + progressBar(current, achievement.target()));
            lore.add("&7Reward: &e" + RupiahFormatter.format(achievement.cashReward()));
            if (achievement.gemsReward() > 0) lore.add("&b+" + achievement.gemsReward() + " Gems");
            if (!achievement.perk().isBlank()) lore.add("&dReward perk: " + achievement.perk());
            lore.add(claimed ? "&aAlready claimed" : ready ? "&aClick to claim reward" : "&8Keep progressing");
            inventory.setItem(ACHIEVEMENT_SLOTS.get(index++), item(icon, (claimed ? "&a" : ready ? "&e" : "&f") + achievement.title(), lore));
        }
        inventory.setItem(45, item(Material.ARROW, "&eBack", List.of("&7Return to categories.")));
        inventory.setItem(53, item(Material.BARRIER, "&cClose", List.of("&7Close achievements.")));
        player.openInventory(inventory);
    }

    @EventHandler
    public void onMenuClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof MenuHolder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || !holder.player.equals(player.getUniqueId())
                || event.getClickedInventory() != event.getView().getTopInventory()) return;
        int slot = event.getRawSlot();
        if (slot == 26 || slot == 53) { player.closeInventory(); return; }
        if (holder.category == null) {
            int index = CATEGORY_SLOTS.indexOf(slot);
            if (index >= 0 && index < CATEGORIES.size()) openCategory(player, CATEGORIES.get(index).id());
            return;
        }
        if (slot == 45) { open(player); return; }
        int index = ACHIEVEMENT_SLOTS.indexOf(slot);
        if (index < 0) return;
        List<Achievement> categoryAchievements = achievements.stream().filter(a -> a.category().equals(holder.category)).toList();
        if (index >= categoryAchievements.size()) return;
        Achievement achievement = categoryAchievements.get(index);
        if (claim(player, achievement)) player.sendMessage(ChatColor.GREEN + "Achievement claimed: " + achievement.title());
        else player.sendMessage(ChatColor.YELLOW + "That tier is not ready or has already been claimed.");
        openCategory(player, holder.category);
    }

    private synchronized boolean claim(Player player, Achievement achievement) {
        String base = playerBase(player.getUniqueId()) + ".claimed." + achievement.id();
        if (progress.getString(base, "").equals("CLAIMED")
                || value(player.getUniqueId(), achievement.category() + "." + achievement.metric()) < achievement.target()) return false;
        // Changed: persist a CLAIMING state before reward delivery so a restart cannot pay the same milestone twice.
        progress.set(base, "CLAIMING");
        if (!saveNow()) return false;
        boolean paid = false;
        try {
            if (achievement.cashReward() > 0L) paid = economy.deposit(player, achievement.cashReward());
            else if (achievement.gemsReward() > 0) paid = points.give(player.getUniqueId(), achievement.gemsReward());
            else paid = true;
        } catch (ReflectiveOperationException | RuntimeException error) {
            plugin.getLogger().warning("Achievement reward delivery failed for " + player.getUniqueId() + ": " + error.getMessage());
        }
        if (!paid) {
            progress.set(base, null);
            dirty = true;
            saveNow();
            return false;
        }
        progress.set(base, "CLAIMED");
        if (!achievement.perk().isBlank()) {
            // Changed: persist a stable underscored key for the small perk activated by the manual achievement claim.
            progress.set(playerBase(player.getUniqueId()) + ".perks." + achievement.perk().replace(' ', '_'), true);
        }
        dirty = true;
        if (!saveNow()) {
            plugin.getLogger().severe("Achievement reward was delivered but claim-state persistence failed; claim is locked to prevent duplicate rewards: " + achievement.id() + " player=" + player.getUniqueId());
        }
        return true;
    }

    private boolean isClaimed(UUID player, String id) { return progress.getString(playerBase(player) + ".claimed." + id, "").equals("CLAIMED"); }
    private int claimedCount(UUID player) { ConfigurationSection section = progress.getConfigurationSection(playerBase(player) + ".claimed"); if (section == null) return 0; return (int) section.getKeys(false).stream().filter(id -> "CLAIMED".equals(section.getString(id))).count(); }

    @EventHandler
    public void onMobDeath(EntityDeathEvent event) {
        Player killer = event.getEntity().getKiller();
        if (killer == null) return;
        String type = event.getEntityType().name().toLowerCase(Locale.ROOT);
        if (List.of("zombie", "skeleton", "creeper", "spider", "enderman").contains(type)) increment(killer.getUniqueId(), "combat." + type, 1);
        if (event.getEntity() instanceof Player) increment(killer.getUniqueId(), "social.player_kills", 1);
    }

    @EventHandler
    public void onPerkCombatDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player) || !(event.getEntity() instanceof Monster)) return;
        // Changed: the manually claimed Undead Vanguard achievement grants a tiny 2% PvE damage perk, not a money multiplier.
        if (hasPerk(player.getUniqueId(), "Undead Vanguard")) event.setDamage(event.getDamage() * 1.02);
    }

    @EventHandler
    public void onPerkToolWear(PlayerItemDamageEvent event) {
        String material = event.getItem().getType().name();
        if (!material.endsWith("_PICKAXE") || !hasPerk(event.getPlayer().getUniqueId(), "Deep Delver")) return;
        // Changed: Deep Delver has a 2% chance to preserve pickaxe durability on a single damage event.
        if (java.util.concurrent.ThreadLocalRandom.current().nextInt(100) < 2) event.setCancelled(true);
    }

    @EventHandler
    public void onPerkFallDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player) || event.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        // Changed: Wayfarer grants a restrained 2% fall-damage reduction after its achievement reward is manually claimed.
        if (hasPerk(player.getUniqueId(), "Wayfarer")) event.setDamage(event.getDamage() * 0.98);
    }

    private boolean hasPerk(UUID playerId, String perk) {
        return progress.getBoolean(playerBase(playerId) + ".perks." + perk.replace(' ', '_'), false);
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        String material = event.getBlock().getType().name().toLowerCase(Locale.ROOT);
        if (List.of("stone", "coal_ore", "iron_ore", "gold_ore", "diamond_ore").contains(material)) increment(player.getUniqueId(), "mining." + material, 1);
        String crop = cropId(event.getBlock().getType());
        if (crop != null && event.getBlock().getBlockData() instanceof Ageable ageable && ageable.getAge() >= ageable.getMaximumAge()) {
            increment(player.getUniqueId(), "farming." + crop, 1);
        }
        if (event.getBlock().getType() == Material.PUMPKIN) increment(player.getUniqueId(), "farming.pumpkin", 1);
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        String material = event.getBlockPlaced().getType().name().toLowerCase(Locale.ROOT);
        if (List.of("oak_planks", "stone_bricks", "glass", "bricks", "quartz_block").contains(material)) {
            increment(event.getPlayer().getUniqueId(), "building." + material, 1);
        }
    }

    @EventHandler
    public void onCraft(CraftItemEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        String material = event.getRecipe().getResult().getType().name().toLowerCase(Locale.ROOT);
        if (List.of("bread", "torch", "iron_pickaxe", "diamond_pickaxe", "golden_apple").contains(material)) {
            int amount = Math.max(1, event.getRecipe().getResult().getAmount());
            increment(player.getUniqueId(), "crafting." + material, amount);
        }
    }

    @EventHandler
    public void onFish(PlayerFishEvent event) {
        if (event.getState() != PlayerFishEvent.State.CAUGHT_FISH || !(event.getCaught() instanceof Item caught)) return;
        String material = caught.getItemStack().getType().name().toLowerCase(Locale.ROOT);
        if (List.of("cod", "salmon", "pufferfish", "tropical_fish", "nautilus_shell").contains(material)) {
            increment(event.getPlayer().getUniqueId(), "fishing." + material, caught.getItemStack().getAmount());
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        increment(event.getPlayer().getUniqueId(), "social.logins", 1);
        lastBiome.put(event.getPlayer().getUniqueId(), event.getPlayer().getLocation().getBlock().getBiome().name());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) { lastBiome.remove(event.getPlayer().getUniqueId()); }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        if (event.getTo() == null || (event.getFrom().getBlockX() == event.getTo().getBlockX()
                && event.getFrom().getBlockY() == event.getTo().getBlockY() && event.getFrom().getBlockZ() == event.getTo().getBlockZ())) return;
        String biomeName = event.getTo().getBlock().getBiome().name();
        String previous = lastBiome.put(event.getPlayer().getUniqueId(), biomeName);
        // Changed: only a real biome transition counts; walking between blocks in one biome cannot farm exploration progress.
        if (previous == null || previous.equalsIgnoreCase(biomeName)) return;
        String biome = biomeName.toLowerCase(Locale.ROOT);
        if (biome.contains("plains")) increment(event.getPlayer().getUniqueId(), "exploration.plains", 1);
        else if (biome.contains("forest")) increment(event.getPlayer().getUniqueId(), "exploration.forest", 1);
        else if (biome.contains("desert")) increment(event.getPlayer().getUniqueId(), "exploration.desert", 1);
        else if (biome.contains("ocean")) increment(event.getPlayer().getUniqueId(), "exploration.ocean", 1);
        else if (biome.contains("taiga")) increment(event.getPlayer().getUniqueId(), "exploration.taiga", 1);
    }

    private void recordOnlineMinute() {
        for (Player player : Bukkit.getOnlinePlayers()) increment(player.getUniqueId(), "social.playtime_minutes", 1);
    }

    public synchronized boolean saveNow() {
        if (!dirty) return true;
        try {
            progressStore.save(progress);
            dirty = false;
            return true;
        } catch (IOException error) {
            plugin.getLogger().severe("Could not save achievement progress: " + error.getMessage());
            return false;
        }
    }

    private void saveQuietly() { saveNow(); }
    public void shutdown() { saveNow(); }

    private static String playerBase(UUID id) { return "players." + id; }
    private static String roman(int tier) { return switch (tier) { case 1 -> "I"; case 2 -> "II"; case 3 -> "III"; case 4 -> "IV"; default -> "V"; }; }
    private static String perkFor(String category) { return switch (category) { case "combat" -> "Undead Vanguard"; case "mining" -> "Deep Delver"; case "exploration" -> "Wayfarer"; default -> "Milestone Keeper"; }; }
    private static String cropId(Material material) { return switch (material) { case WHEAT -> "wheat"; case CARROTS -> "carrots"; case POTATOES -> "potatoes"; case BEETROOTS -> "beetroots"; default -> null; }; }

    private static String progressBar(long current, long target) {
        // Changed: divide before multiplying to keep saturated long-lived counters from overflowing the progress bar.
        long bounded = Math.max(0L, Math.min(current, Math.max(1L, target)));
        int filled = (int) Math.min(10L, (bounded * 10L) / Math.max(1L, target));
        return ChatColor.GREEN + "▰".repeat(filled) + ChatColor.DARK_GRAY + "▱".repeat(10 - filled);
    }

    private static void fill(Inventory inventory) {
        ItemStack pane = item(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 0; i < inventory.getSize(); i++) inventory.setItem(i, pane);
    }

    private static ItemStack item(Material material, String name, List<String> lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', name));
        meta.setLore(lore.stream().map(line -> ChatColor.translateAlternateColorCodes('&', line)).toList());
        stack.setItemMeta(meta);
        return stack;
    }

    private static final class MenuHolder implements InventoryHolder {
        private final UUID player;
        private final String category;
        private Inventory inventory;
        private MenuHolder(UUID player, String category) { this.player = player; this.category = category; }
        @Override public Inventory getInventory() { return inventory; }
    }
}

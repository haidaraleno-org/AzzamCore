package id.azzam.server.core.quest;

import id.azzam.server.core.economy.PlayerPointsBridge;
import id.azzam.server.core.achievement.AchievementService;
import id.azzam.server.core.economy.VaultBridge;
import id.azzam.server.core.rank.RankUpgradeService;
import id.azzam.server.core.npc.NpcDialogueMenuService;
import id.azzam.server.core.npc.NpcLocationStore;
import id.azzam.server.core.npc.NpcPresentationService;
import id.azzam.server.core.npc.NpcSpawnLocation;
import id.azzam.server.core.storage.AtomicYamlStore;
import id.azzam.server.core.util.RupiahFormatter;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.Location;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Three dedicated NPC questlines, mini-trials, a free VIP grand reward and per-NPC UTC repeatables. */
public final class QuestService implements Listener {
    private static final String TITLE = "Azzam Quest Journal";
    private static final List<String> LINE_IDS = List.of("town", "mining", "guardian");
    // Changed: use plain, familiar role labels; the distinct staff references remain stable and separate from quest storage IDs.
    private static final Map<String, String> LINE_TITLES = Map.of(
            "town", "Town Guide", "mining", "Miner", "guardian", "Guard");
    private static final List<Quest> MAIN = List.of(
            new Quest("town_01", "town", "A New Beginning", "Collect 32 Oak Logs", Material.OAK_LOG, null, 32, 180, 0, QuestKind.COLLECT),
            new Quest("town_02", "town", "Stone Foundations", "Break 48 Stone", Material.STONE, null, 48, 220, 0, QuestKind.BREAK),
            new Quest("town_03", "town", "Fields of Plenty", "Collect 32 Wheat", Material.WHEAT, null, 32, 280, 1, QuestKind.COLLECT),
            new Quest("mining_01", "mining", "Coal for the Forges", "Break 24 Coal Ore", Material.COAL_ORE, null, 24, 250, 0, QuestKind.BREAK),
            new Quest("mining_02", "mining", "Iron Reserves", "Collect 8 Iron Ingots", Material.IRON_INGOT, null, 8, 350, 1, QuestKind.COLLECT),
            new Quest("mining_03", "mining", "A Brilliant Discovery", "Break 4 Diamond Ore", Material.DIAMOND_ORE, null, 4, 500, 2, QuestKind.BREAK),
            new Quest("guardian_01", "guardian", "The First Threat", "Defeat 8 Zombies", null, EntityType.ZOMBIE, 8, 300, 0, QuestKind.KILL),
            new Quest("guardian_02", "guardian", "Bone and Arrow", "Defeat 10 Skeletons", null, EntityType.SKELETON, 10, 420, 1, QuestKind.KILL),
            new Quest("guardian_03", "guardian", "Ender Challenge", "Defeat 4 Endermen", null, EntityType.ENDERMAN, 4, 650, 2, QuestKind.KILL)
    );
    private static final List<Quest> MINI = List.of(
            new Quest("mini_01", "grand", "A Small Favor", "Collect 12 Bread", Material.BREAD, null, 12, 100, 0, QuestKind.COLLECT),
            new Quest("mini_02", "grand", "One Last Hunt", "Defeat 4 Spiders", null, EntityType.SPIDER, 4, 125, 1, QuestKind.KILL),
            new Quest("mini_03", "grand", "A Token of Trust", "Collect 3 Emeralds", Material.EMERALD, null, 3, 175, 1, QuestKind.COLLECT)
    );
    // Changed: each dedicated NPC gets three different daily repeatables after their own story is completed.
    private static final List<Quest> DAILY = List.of(
            new Quest("daily_town_logs", "town", "Daily Timber", "Collect 16 Oak Logs", Material.OAK_LOG, null, 16, 60, 0, QuestKind.COLLECT),
            new Quest("daily_town_wheat", "town", "Daily Harvest", "Collect 16 Wheat", Material.WHEAT, null, 16, 70, 0, QuestKind.COLLECT),
            new Quest("daily_town_stone", "town", "Daily Masonry", "Break 24 Stone", Material.STONE, null, 24, 65, 0, QuestKind.BREAK),
            new Quest("daily_mining_coal", "mining", "Daily Coal Run", "Break 12 Coal Ore", Material.COAL_ORE, null, 12, 75, 0, QuestKind.BREAK),
            new Quest("daily_mining_iron", "mining", "Daily Iron Delivery", "Collect 3 Iron Ingots", Material.IRON_INGOT, null, 3, 90, 1, QuestKind.COLLECT),
            new Quest("daily_mining_deepslate", "mining", "Daily Deepslate", "Break 20 Deepslate", Material.DEEPSLATE, null, 20, 80, 0, QuestKind.BREAK),
            new Quest("daily_guard_zombie", "guardian", "Daily Zombie Patrol", "Defeat 4 Zombies", null, EntityType.ZOMBIE, 4, 80, 0, QuestKind.KILL),
            new Quest("daily_guard_skeleton", "guardian", "Daily Skeleton Patrol", "Defeat 4 Skeletons", null, EntityType.SKELETON, 4, 95, 1, QuestKind.KILL),
            new Quest("daily_guard_spider", "guardian", "Daily Spider Patrol", "Defeat 5 Spiders", null, EntityType.SPIDER, 5, 75, 0, QuestKind.KILL)
    );

    private enum QuestKind { COLLECT, BREAK, KILL }
    private record Quest(String id, String line, String title, String description, Material material, EntityType entity,
                         int amount, long rupiah, int gems, QuestKind kind) {}

    private final JavaPlugin plugin;
    private final AtomicYamlStore store;
    private final VaultBridge economy;
    private final PlayerPointsBridge points;
    private final RankUpgradeService ranks;
    private final NpcDialogueMenuService dialogueMenus;
    private final NpcLocationStore npcLocations;
    private final NamespacedKey npcKey;
    private AchievementService achievements;

    public QuestService(JavaPlugin plugin, AtomicYamlStore store, VaultBridge economy,
                        PlayerPointsBridge points, RankUpgradeService ranks, NpcDialogueMenuService dialogueMenus,
                        NpcLocationStore npcLocations) {
        this.plugin = plugin;
        this.store = store;
        this.economy = economy;
        this.points = points;
        this.ranks = ranks;
        this.dialogueMenus = dialogueMenus;
        this.npcLocations = npcLocations;
        this.npcKey = new NamespacedKey(plugin, "quest-npc-id");
    }

    // Changed: quest completion milestones share the independent, manually claimable achievement ledger.
    public void setAchievementService(AchievementService service) { this.achievements = service; }

    /** Staff placement stores the location in npc.yml and replaces only the matching tagged NPC. */
    public boolean placeNpc(Player staff, String lineId) {
        String normalized = normalizeLine(lineId);
        if (normalized == null) return false;
        // Changed: keep quest NPCs visible in front of staff instead of spawning inside their player model.
        Location target = NpcSpawnLocation.inFront(staff.getLocation());
        if (target == null) {
            tell(staff, "No safe, grounded space was found in front of you. Move to an open area and try again.");
            return false;
        }
        Villager villager = createNpc(target, normalized);
        if (villager == null || !npcLocations.save(npcReference(normalized), target, LINE_TITLES.get(normalized))) {
            if (villager != null) villager.remove();
            tell(staff, "The NPC location could not be saved; the previous saved position was kept.");
            return false;
        }
        // Changed: persist the replacement first so a failed disk write cannot remove the previous working NPC.
        removeTaggedEntities(npcReference(normalized), villager);
        tell(staff, LINE_TITLES.get(normalized) + " placed in front of you and saved to npc.yml.");
        // Changed: detect immediate cleanup by another plugin instead of reporting a successful but invisible placement.
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!villager.isValid() || villager.isDead()) {
                tell(staff, LINE_TITLES.get(normalized) + " was removed immediately after spawning; check entity-cleanup plugins.");
                plugin.getLogger().warning("Quest NPC " + npcReference(normalized) + " became invalid after placement.");
            }
        }, 2L);
        return true;
    }

    private Villager createNpc(Location location, String normalized) {
        try {
            location.getChunk().load();
            // Changed: attach NPC identity and anti-despawn flags before Paper emits the entity spawn event.
            return location.getWorld().spawn(location, Villager.class, villager -> {
                NpcPresentationService.configure(villager);
                villager.setMetadata("NPC", new FixedMetadataValue(plugin, true));
                villager.setCustomNameVisible(true);
                villager.customName(LegacyComponentSerializer.legacySection().deserialize("§6" + LINE_TITLES.get(normalized)));
                villager.getPersistentDataContainer().set(npcKey, PersistentDataType.STRING, npcReference(normalized));
            });
        } catch (RuntimeException error) {
            plugin.getLogger().warning("Could not spawn quest NPC " + npcReference(normalized) + ": " + error.getMessage());
            return null;
        }
    }

    /** Recreates configured quest NPCs after restart; stored chunks are loaded before new entities are spawned. */
    public void restoreConfiguredNpcs() {
        for (String lineId : LINE_IDS) {
            NpcLocationStore.StoredNpc saved = npcLocations.get(npcReference(lineId));
            if (saved == null) continue;
            Location location = saved.location();
            location.getChunk().load();
            Villager villager = createNpc(location, lineId);
            if (villager == null) {
                plugin.getLogger().warning("Could not restore quest NPC " + npcReference(lineId) + " from npc.yml.");
                continue;
            }
            removeTaggedEntities(npcReference(lineId), villager);
        }
    }

    /** Backwards-compatible setup alias: the old guide alias now places the Town Guide. */
    public boolean placeGuide(Player staff) { return placeNpc(staff, "town"); }

    /** Removes one or all quest NPCs in every loaded world and clears their saved references. */
    public int removeNpc(String requestedLine) {
        String normalized = requestedLine == null || requestedLine.equalsIgnoreCase("all")
                ? "all" : normalizeLine(requestedLine);
        if (normalized == null) return -1;
        // Changed: clear the persistent reference before deleting entities; on disk failure, the existing NPC remains in place.
        boolean cleared = normalized.equals("all")
                ? npcLocations.clearMany(npcReference("town"), npcReference("mining"), npcReference("guardian"))
                : npcLocations.clear(npcReference(normalized));
        if (!cleared) {
            plugin.getLogger().warning("Could not update npc.yml; quest NPC removal was cancelled.");
            return -1;
        }
        int removed = 0;
        for (org.bukkit.World world : Bukkit.getWorlds()) {
            for (Villager villager : world.getEntitiesByClass(Villager.class)) {
                String rawId = villager.getPersistentDataContainer().get(npcKey, PersistentDataType.STRING);
                String existingId = normalizeLine(rawId);
                boolean legacyTownGuide = normalized.equals("all") || normalized.equals("town");
                if ((existingId != null && (normalized.equals("all") || normalized.equals(existingId)))
                        || (legacyTownGuide && "guide".equalsIgnoreCase(rawId))) {
                    villager.remove();
                    removed++;
                }
            }
        }
        return removed;
    }

    private int removeTaggedEntities(String reference, Villager keep) {
        int removed = 0;
        for (org.bukkit.World world : Bukkit.getWorlds()) {
            for (Villager villager : world.getEntitiesByClass(Villager.class)) {
                String rawId = villager.getPersistentDataContainer().get(npcKey, PersistentDataType.STRING);
                String existingId = normalizeLine(rawId);
                if ((reference.equalsIgnoreCase(rawId)
                        || (reference.equals("town-steward") && "guide".equalsIgnoreCase(rawId))
                        || (reference.equals("guard") && "sentinel".equalsIgnoreCase(rawId)))
                        && villager != keep) {
                    villager.remove();
                    removed++;
                } else if (reference.equals("town-steward") && "town".equalsIgnoreCase(rawId) && villager != keep) {
                    villager.remove();
                    removed++;
                }
            }
        }
        return removed;
    }

    /** Changed: expose a durable completed-quest count for the bank-account unlock requirement. */
    public int completedQuestCount(UUID playerId) {
        try {
            YamlConfiguration data = store.load();
            String base = base(playerId);
            int recorded = data.getInt(base + ".stats.completed-total", -1);
            if (recorded >= 0) return recorded;
            int legacyCount = LINE_IDS.stream().mapToInt(line -> lineStage(data, base, line)).sum()
                    + Math.max(0, Math.min(MINI.size(), data.getInt(base + ".mini-stage", 0)));
            return Math.max(legacyCount, data.getInt(base + ".completed-count", 0));
        } catch (IOException error) {
            plugin.getLogger().warning("Could not read completed quest count for " + playerId + ": " + error.getMessage());
            return 0;
        }
    }

    /** Left-clicking a quest NPC opens its journal; the attack event is canceled before damage is applied. */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = false)
    public void onNpcLeftClick(PrePlayerAttackEntityEvent event) {
        if (!(event.getAttacked() instanceof Villager villager)) return;
        String lineId = normalizeLine(villager.getPersistentDataContainer().get(npcKey, PersistentDataType.STRING));
        if (lineId == null) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        String selectedLine = lineId;
        List<String> lines = dialogue(lineId);
        // Changed: the quest NPC uses the same cross-client Continue menu, opened by left-click for Bedrock accessibility.
        dialogueMenus.open(player, LINE_TITLES.get(lineId), List.of(
                new NpcDialogueMenuService.Page(LINE_TITLES.get(lineId), List.of(lines.getFirst())),
                new NpcDialogueMenuService.Page("Your Assignment", List.of(lines.get(1)))),
                "&a&lContinue", ignored -> open(player, selectedLine));
    }

    /** Right-clicking a tagged villager is suppressed so vanilla trading never competes with the NPC interaction. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onNpcRightClick(PlayerInteractEntityEvent event) {
        if (event.getRightClicked() instanceof Villager villager
                && normalizeLine(villager.getPersistentDataContainer().get(npcKey, PersistentDataType.STRING)) != null) {
            event.setCancelled(true);
        }
    }

    /** /quests opens the central journal with all three dedicated storylines. */
    public void open(Player player) {
        open(player, "all");
    }

    /** NPC interaction opens the same journal focused on that NPC's questline. */
    public void open(Player player, String requestedLine) {
        String viewLine = "all".equalsIgnoreCase(requestedLine) ? "all" : normalizeLine(requestedLine);
        if (viewLine == null) viewLine = "all";
        try {
            YamlConfiguration data = store.load();
            String base = base(player.getUniqueId());
            // Changed: migrate earlier linear progress into the three dedicated NPC tracks and persist once.
            if (migrateLegacyProgress(data, base)) store.save(data);
            int miniStage = data.getInt(base + ".mini-stage", 0);
            String active = data.getString(base + ".active", "");
            Holder holder = new Holder(player.getUniqueId(), viewLine);
            Inventory inventory = Bukkit.createInventory(holder, 54, TITLE + ("all".equals(viewLine) ? "" : " - " + LINE_TITLES.get(viewLine)));
            holder.inventory = inventory;
            ItemStack pane = item(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
            for (int slot = 0; slot < 54; slot++) inventory.setItem(slot, pane);

            String[] headings = {"town", "mining", "guardian"};
            Material[] headingIcons = {Material.OAK_SIGN, Material.SPRUCE_SIGN, Material.SHIELD};
            int[] headingSlots = {9, 18, 27};
            int[][] questSlots = {{10, 12, 14}, {19, 21, 23}, {28, 30, 32}};
            for (int lineIndex = 0; lineIndex < headings.length; lineIndex++) {
                String lineId = headings[lineIndex];
                int stage = lineStage(data, base, lineId);
                boolean selected = "all".equals(viewLine) || viewLine.equals(lineId);
                inventory.setItem(headingSlots[lineIndex], item(headingIcons[lineIndex],
                        (stage >= 3 ? "&a" : selected ? "&e" : "&7") + LINE_TITLES.get(lineId),
                        List.of("&7Questline progress: &f" + Math.min(stage, 3) + "/3",
                                stage >= 3 ? "&aDaily repeatables unlocked." : "&7Complete all three tasks to unlock dailies.",
                                selected ? "&fSpeak to this NPC to focus this line." : "&8Talk to this NPC to work on its tasks.")));
                List<Quest> lineQuests = mainForLine(lineId);
                for (int taskIndex = 0; taskIndex < lineQuests.size(); taskIndex++) {
                    Quest quest = lineQuests.get(taskIndex);
                    boolean finished = taskIndex < stage;
                    boolean current = taskIndex == stage && selected;
                    inventory.setItem(questSlots[lineIndex][taskIndex], questItem(quest, finished, current,
                            progress(player, data, base, quest, active), selected));
                }
            }

            boolean allMainDone = allLinesComplete(data, base);
            for (int i = 0; i < MINI.size(); i++) {
                Quest quest = MINI.get(i);
                boolean finished = i < miniStage;
                inventory.setItem(37 + i, questItem(quest, finished, allMainDone && i == miniStage,
                        progress(player, data, base, quest, active), allMainDone));
            }
            for (int i = 0; i < DAILY.size(); i++) {
                Quest quest = DAILY.get(i);
                boolean lineDone = lineStage(data, base, quest.line()) >= 3;
                boolean selected = "all".equals(viewLine) || viewLine.equals(quest.line());
                String today = LocalDate.now(ZoneOffset.UTC).toString();
                boolean claimed = today.equals(data.getString(base + ".repeat." + quest.id() + ".date", ""));
                inventory.setItem(40 + i, questItem(quest, claimed, lineDone && selected && !claimed,
                        progress(player, data, base, quest, active), lineDone && selected));
            }
            boolean grandReady = allMainDone && miniStage >= MINI.size();
            inventory.setItem(49, item(grandReady ? Material.NETHER_STAR : Material.BEACON,
                    grandReady ? "&aGrand Reward: Free VIP" : "&eGrand Reward: VIP",
                    List.of(grandReady ? "&7Click to claim your free VIP rank." : "&7Finish all 3 NPC questlines and 3 mini-trials first.",
                            "&7Town Guide, Miner and Guard.")));
            inventory.setItem(4, item(Material.WRITABLE_BOOK, "&eQuest Journal", List.of(
                    "&7Town Guide: &f" + lineStage(data, base, "town") + "/3",
                    "&7Miner: &f" + lineStage(data, base, "mining") + "/3",
                    "&7Guard: &f" + lineStage(data, base, "guardian") + "/3",
                    "&7Mini-trials: &f" + Math.min(miniStage, MINI.size()) + "/" + MINI.size(),
                    "&7Repeatable quests unlock separately from each NPC.")));
            player.openInventory(inventory);
        } catch (IOException error) {
            plugin.getLogger().warning("Could not open quests for " + player.getUniqueId() + ": " + error.getMessage());
            tell(player, "Your quest journal could not be loaded. Contact staff.");
        }
    }

    @EventHandler
    public void onQuestMenuClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || !holder.player.equals(player.getUniqueId())
                || event.getClickedInventory() != event.getView().getTopInventory()) return;
        int slot = event.getRawSlot();
        try {
            YamlConfiguration data = store.load();
            String base = base(player.getUniqueId());
            // Changed: migrate earlier linear progress before interpreting a quest-menu click.
            if (migrateLegacyProgress(data, base)) store.save(data);
            int miniStage = data.getInt(base + ".mini-stage", 0);
            if (slot == 49) { claimGrandReward(player, data, base, miniStage); open(player, holder.viewLine); return; }
            Quest quest = questForSlot(slot);
            if (quest != null && ("all".equals(holder.viewLine) || holder.viewLine.equals(quest.line()) || "grand".equals(quest.line()))) {
                interactQuest(player, data, base, quest);
                open(player, holder.viewLine);
            }
        } catch (IOException error) {
            plugin.getLogger().warning("Quest interaction could not persist for " + player.getUniqueId() + ": " + error.getMessage());
            tell(player, "Your quest progress could not be saved. Please contact staff.");
        }
    }

    @EventHandler
    public void onQuestMenuDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) event.setCancelled(true);
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        try {
            YamlConfiguration data = store.load();
            String base = base(event.getPlayer().getUniqueId());
            String active = data.getString(base + ".active", "");
            Quest quest = find(active);
            if (quest != null && quest.kind() == QuestKind.BREAK && quest.material() == event.getBlock().getType()) {
                data.set(base + ".progress", Math.min(quest.amount(), data.getInt(base + ".progress", 0) + 1));
                store.save(data);
            }
        } catch (IOException error) { plugin.getLogger().warning("Could not save quest block progress: " + error.getMessage()); }
    }

    @EventHandler
    public void onQuestKill(EntityDeathEvent event) {
        Player killer = event.getEntity().getKiller();
        if (killer == null) return;
        try {
            YamlConfiguration data = store.load();
            String base = base(killer.getUniqueId());
            Quest quest = find(data.getString(base + ".active", ""));
            if (quest != null && quest.kind() == QuestKind.KILL && quest.entity() == event.getEntityType()) {
                data.set(base + ".progress", Math.min(quest.amount(), data.getInt(base + ".progress", 0) + 1));
                store.save(data);
            }
        } catch (IOException error) { plugin.getLogger().warning("Could not save quest kill progress: " + error.getMessage()); }
    }

    private void interactQuest(Player player, YamlConfiguration data, String base, Quest quest) throws IOException {
        boolean mini = quest.line().equals("grand");
        boolean daily = quest.id().startsWith("daily_");
        boolean main = !mini && !daily;
        if (mini && !allLinesComplete(data, base)) { tell(player, "Complete all three NPC questlines before the mini-trials."); return; }
        if (daily && lineStage(data, base, quest.line()) < 3) { tell(player, "Finish this NPC's questline to unlock its repeatable tasks."); return; }
        String pendingClaim = data.getString(base + ".claim-pending", "");
        if (!pendingClaim.isBlank()) {
            tell(player, "A previous quest reward is awaiting staff reconciliation. Please contact staff before claiming another quest.");
            return;
        }
        int currentStage = mini ? data.getInt(base + ".mini-stage", 0) : lineStage(data, base, quest.line());
        int taskIndex = main ? mainForLine(quest.line()).indexOf(quest) : mini ? MINI.indexOf(quest) : -1;
        if (main && taskIndex != currentStage) { tell(player, "This task is not unlocked yet."); return; }
        if (mini && taskIndex != currentStage) { tell(player, "Complete the previous mini-trial first."); return; }
        if (daily) {
            String dateKey = base + ".repeat." + quest.id() + ".date";
            if (LocalDate.now(ZoneOffset.UTC).toString().equals(data.getString(dateKey, ""))) { tell(player, "You have already claimed this repeatable task today."); return; }
        }
        String active = data.getString(base + ".active", "");
        // Changed: one active task is allowed at a time; switching NPCs cannot silently discard saved progress.
        if (!active.isBlank() && !active.equals(quest.id())) {
            tell(player, "Finish your active quest (" + active + ") before accepting another task.");
            return;
        }
        if (!active.equals(quest.id())) {
            data.set(base + ".active", quest.id());
            data.set(base + ".progress", 0);
            store.save(data);
            tell(player, "Accepted: " + quest.title() + ". " + quest.description() + ".");
            return;
        }
        int progress = progress(player, data, base, quest, active);
        if (progress < quest.amount()) {
            tell(player, "Progress: " + progress + "/" + quest.amount() + ". Keep going!");
            return;
        }
        boolean collectedItems = quest.kind() == QuestKind.COLLECT;
        if (collectedItems && count(player, quest.material()) < quest.amount()) {
            tell(player, "You need the required items in your inventory to claim this task.");
            return;
        }
        // Changed: persist the pending claim before consuming items or issuing either currency, so a crash cannot create a free repeat.
        data.set(base + ".claim-pending", quest.id());
        store.save(data);
        if (collectedItems && !consume(player, quest.material(), quest.amount())) {
            data.set(base + ".claim-pending", "");
            store.save(data);
            tell(player, "Your inventory changed before the claim was processed. Try again.");
            return;
        }
        if (!grantQuestReward(player, quest.rupiah(), quest.gems())) {
            data.set(base + ".claim-pending", "");
            store.save(data);
            if (collectedItems) restore(player, quest.material(), quest.amount());
            tell(player, "Your reward could not be delivered. The quest was not advanced and your collected items were returned.");
            return;
        }
        if (daily) {
            data.set(base + ".repeat." + quest.id() + ".date", LocalDate.now(ZoneOffset.UTC).toString());
        } else if (mini) {
            data.set(base + ".mini-stage", currentStage + 1);
        } else {
            data.set(base + ".lines." + quest.line() + ".stage", currentStage + 1);
        }
        data.set(base + ".active", "");
        data.set(base + ".progress", 0);
        data.set(base + ".claim-pending", "");
        // Changed: persist a lifetime completion counter so the bank NPC can require two finished quests without guessing from GUI state.
        data.set(base + ".stats.completed-total", data.getInt(base + ".stats.completed-total", 0) + 1);
        // Changed: clear the pending marker and advance only after both reward providers confirmed delivery.
        store.save(data);
        // Changed: the achievement counter advances only after both quest rewards and quest progress have been persisted.
        if (achievements != null) {
            achievements.increment(player.getUniqueId(), "questing.completed", 1);
            achievements.increment(player.getUniqueId(), daily ? "questing.daily" : mini ? "questing.mini" : "questing.main", 1);
        }
        tell(player, "Completed " + quest.title() + "! Reward: " + RupiahFormatter.format(quest.rupiah()) + " and " + quest.gems() + " Gems.");
    }

    private void claimGrandReward(Player player, YamlConfiguration data, String base, int miniStage) throws IOException {
        if (!allLinesComplete(data, base) || miniStage < MINI.size()) { tell(player, "Complete all 9 tasks across the 3 NPC questlines and all 3 mini-trials first."); return; }
        if (data.getBoolean(base + ".grand-claimed", false) || data.getBoolean(base + ".grand-pending", false)) { tell(player, "Your grand reward has already been claimed or is being processed."); return; }
        // Changed: existing premium, creator and staff ranks receive Gems rather than an unsafe rank downgrade/overwrite.
        if (player.hasPermission("commandwhitelist.group.vip") || player.hasPermission("commandwhitelist.group.vipplus")
                || player.hasPermission("commandwhitelist.group.mvp") || player.hasPermission("commandwhitelist.group.mvpplus")
                || player.hasPermission("commandwhitelist.group.elite") || player.hasPermission("commandwhitelist.group.mythic")
                || player.hasPermission("commandwhitelist.group.youtuber") || player.hasPermission("commandwhitelist.group.helper")
                || player.hasPermission("commandwhitelist.group.mod") || player.hasPermission("commandwhitelist.group.admin")
                || player.hasPermission("commandwhitelist.group.dev") || player.hasPermission("commandwhitelist.group.co-owner")
                || player.hasPermission("commandwhitelist.group.owner")) {
            try {
                if (!points.give(player.getUniqueId(), 80)) { tell(player, "VIP reward compensation failed; contact staff."); return; }
            } catch (ReflectiveOperationException error) { tell(player, "VIP reward compensation failed; contact staff."); return; }
            data.set(base + ".grand-claimed", true);
            store.save(data);
            if (achievements != null) { achievements.increment(player.getUniqueId(), "questing.grand", 1); achievements.increment(player.getUniqueId(), "questing.completed", 1); }
            tell(player, "You already own a premium rank, so you received 80 Gems instead of a duplicate VIP rank.");
            return;
        }
        if (ranks == null) { tell(player, "The rank service is unavailable. Contact staff."); return; }
        data.set(base + ".grand-pending", true);
        store.save(data);
        ranks.upgrade(player, "vip", false, false).whenComplete((result, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
            try {
                YamlConfiguration latest = store.load();
                if (error != null || result == null || !result.success()) {
                    latest.set(base + ".grand-pending", false);
                    store.save(latest);
                    tell(player, "The free VIP reward could not be assigned. Your claim remains available; contact staff.");
                    return;
                }
                latest.set(base + ".grand-claimed", true);
                latest.set(base + ".grand-pending", false);
                store.save(latest);
                if (achievements != null) { achievements.increment(player.getUniqueId(), "questing.grand", 1); achievements.increment(player.getUniqueId(), "questing.completed", 1); }
                tell(player, "Grand questline complete! You earned the VIP rank. " + result.message());
            } catch (IOException saveError) {
                plugin.getLogger().severe("VIP quest claim state could not be saved for " + player.getUniqueId());
            }
        }));
    }

    // Changed: reward delivery is all-or-recoverable; Gems are rolled back if the Vault cash credit fails.
    private boolean grantQuestReward(Player player, long money, int gems) {
        boolean gemsGranted = false;
        try {
            if (gems > 0) {
                if (!points.give(player.getUniqueId(), gems)) return false;
                gemsGranted = true;
            }
            if (money > 0 && !economy.deposit(player, money)) {
                if (gemsGranted && !points.take(player.getUniqueId(), gems)) {
                    plugin.getLogger().severe("URGENT: could not roll back quest Gems after cash reward failure for " + player.getUniqueId());
                }
                return false;
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException error) {
            if (gemsGranted) {
                try {
                    if (!points.take(player.getUniqueId(), gems)) {
                        plugin.getLogger().severe("URGENT: could not roll back quest Gems after reward exception for " + player.getUniqueId());
                    }
                } catch (ReflectiveOperationException rollbackError) {
                    plugin.getLogger().severe("URGENT: quest Gems rollback failed for " + player.getUniqueId() + ": " + rollbackError.getMessage());
                }
            }
            plugin.getLogger().warning("Quest reward delivery failed for " + player.getUniqueId() + ": " + error.getMessage());
            return false;
        }
    }

    // Changed: return consumed quest items when the external economy or Gems provider declines a reward.
    private static void restore(Player player, Material material, int amount) {
        var leftovers = player.getInventory().addItem(new ItemStack(material, amount));
        leftovers.values().forEach(item -> player.getWorld().dropItemNaturally(player.getLocation(), item));
    }

    private Quest questForSlot(int slot) {
        int[] mainSlots = {10, 12, 14, 19, 21, 23, 28, 30, 32};
        for (int i = 0; i < mainSlots.length; i++) if (slot == mainSlots[i]) return MAIN.get(i);
        if (slot >= 37 && slot <= 39) return MINI.get(slot - 37);
        if (slot >= 40 && slot <= 48) return DAILY.get(slot - 40);
        return null;
    }

    private int progress(Player player, YamlConfiguration data, String base, Quest quest, String active) {
        if (!quest.id().equals(active)) return 0;
        if (quest.kind() == QuestKind.COLLECT) return count(player, quest.material());
        return Math.min(quest.amount(), data.getInt(base + ".progress", 0));
    }

    private static int count(Player player, Material material) {
        int count = 0;
        for (ItemStack item : player.getInventory().getContents()) if (item != null && item.getType() == material) count += item.getAmount();
        return count;
    }

    private static boolean consume(Player player, Material material, int amount) {
        if (count(player, material) < amount) return false;
        int remaining = amount;
        for (int slot = 0; slot < player.getInventory().getSize() && remaining > 0; slot++) {
            ItemStack item = player.getInventory().getItem(slot);
            if (item == null || item.getType() != material) continue;
            int take = Math.min(remaining, item.getAmount());
            item.setAmount(item.getAmount() - take);
            remaining -= take;
            if (item.getAmount() <= 0) player.getInventory().setItem(slot, null);
        }
        return remaining == 0;
    }

    private ItemStack questItem(Quest quest, boolean finished, boolean unlocked, int progress, boolean selected) {
        String status = finished ? "&aCompleted" : !unlocked ? "&8Locked" : "&eAvailable";
        String[] rewardLines = {"&7Reward: &f" + RupiahFormatter.format(quest.rupiah()) + " &7+ &f" + quest.gems() + " Gems"};
        List<String> lore = new ArrayList<>(List.of("&7" + quest.description(), "&7Progress: &f" + Math.min(progress, quest.amount()) + "/" + quest.amount(),
                rewardLines[0], status, unlocked ? "&fClick to accept/claim." : "&8Finish earlier tasks first."));
        if (!selected) lore.add("&8Speak with the matching NPC to focus this questline.");
        return item(finished ? Material.LIME_DYE : unlocked ? icon(quest) : Material.GRAY_DYE,
                (finished ? "&a" : unlocked ? "&e" : "&7") + quest.title(), lore);
    }

    private static Material icon(Quest quest) { return quest.material() == null ? Material.IRON_SWORD : quest.material(); }

    private static Quest find(String id) {
        if (id == null || id.isBlank()) return null;
        for (Quest quest : MAIN) if (quest.id().equals(id)) return quest;
        for (Quest quest : MINI) if (quest.id().equals(id)) return quest;
        for (Quest quest : DAILY) if (quest.id().equals(id)) return quest;
        return null;
    }

    private static List<Quest> mainForLine(String lineId) {
        return MAIN.stream().filter(quest -> quest.line().equals(lineId)).toList();
    }

    private static int lineStage(YamlConfiguration data, String base, String lineId) {
        return Math.max(0, Math.min(3, data.getInt(base + ".lines." + lineId + ".stage", 0)));
    }

    private static boolean allLinesComplete(YamlConfiguration data, String base) {
        return LINE_IDS.stream().allMatch(line -> lineStage(data, base, line) >= 3);
    }

    /** Changed: convert the earlier linear quest counter into the new per-NPC questline stages without losing earned progress. */
    private static boolean migrateLegacyProgress(YamlConfiguration data, String base) {
        if (!data.contains(base + ".main-stage")) return false;
        boolean hasNewProgress = LINE_IDS.stream().anyMatch(line -> data.contains(base + ".lines." + line + ".stage"));
        if (hasNewProgress) return false;
        // Changed: preserve the old linear completion count while distributing its completed tasks into the new NPC questlines.
        int legacyStage = Math.max(0, Math.min(9, data.getInt(base + ".main-stage", 0)));
        int townStage = legacyStage >= 4 ? 3 : Math.min(2, legacyStage);
        int miningStage = legacyStage >= 9 ? 3 : legacyStage >= 8 ? 2 : legacyStage >= 5 ? 1 : 0;
        int guardianStage = legacyStage >= 9 ? 3 : legacyStage >= 6 ? 2 : legacyStage >= 3 ? 1 : 0;
        data.set(base + ".lines.town.stage", townStage);
        data.set(base + ".lines.mining.stage", miningStage);
        data.set(base + ".lines.guardian.stage", guardianStage);
        // Changed: map an in-progress quest from the old single NPC to the equivalent new NPC quest.
        String oldActive = data.getString(base + ".active", "");
        String mapped = switch (oldActive) {
            case "main_01" -> "town_01";
            case "main_02" -> "town_02";
            case "main_03" -> "guardian_01";
            case "main_04" -> "town_03";
            case "main_05" -> "mining_01";
            case "main_06" -> "guardian_02";
            case "main_07" -> "mining_02";
            case "main_08" -> "mining_03";
            case "main_09" -> "guardian_03";
            default -> oldActive;
        };
        data.set(base + ".active", mapped);
        data.set(base + ".main-stage", null);
        return true;
    }

    private static String normalizeLine(String lineId) {
        if (lineId == null) return null;
        String normalized = lineId.toLowerCase(Locale.ROOT);
        // Changed: accept the new descriptive NPC references while preserving stored town/mining/guardian progress IDs.
        if (normalized.equals("guide") || normalized.equals("town") || normalized.equals("steward")
                || normalized.equals("town-steward") || normalized.equals("townsteward")) return "town";
        if (normalized.equals("mining") || normalized.equals("miner") || normalized.equals("prospector")) return "mining";
        if (normalized.equals("guardian") || normalized.equals("guard") || normalized.equals("sentinel")) return "guardian";
        return null;
    }

    private static String npcReference(String lineId) {
        // Changed: staff commands and NPC identity tags use unique names rather than generic internal questline keys.
        return switch (lineId) {
            case "town" -> "town-steward";
            case "mining" -> "prospector";
            case "guardian" -> "guard";
            default -> lineId;
        };
    }

    private static List<String> dialogue(String lineId) {
        return switch (lineId) {
            case "town" -> List.of("Welcome, traveler. The town needs reliable hands.", "Help rebuild our stores and roads. Your work will unlock repeatable town requests.");
            case "mining" -> List.of("The mines are running low on supplies.", "Prove your skill underground; each completed stage unlocks new mining requests.");
            case "guardian" -> List.of("The night grows dangerous beyond the walls.", "Defeat the threats facing our people. Complete all three NPC storylines for the grand trial.");
            default -> List.of("Welcome, traveler.");
        };
    }

    private void tell(Player player, String message) {
        String prefix = plugin.getConfig().getString("messages.action-prefixes.rewards", "&f[&fAzzamRewards&f] &r");
        player.sendMessage(ChatColor.translateAlternateColorCodes('&', prefix + message));
    }

    private static String base(UUID uuid) { return "players." + uuid; }

    private static ItemStack item(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', name));
        meta.setLore(lore.stream().map(line -> ChatColor.translateAlternateColorCodes('&', line)).toList());
        item.setItemMeta(meta);
        return item;
    }

    private static final class Holder implements InventoryHolder {
        private final UUID player;
        private final String viewLine;
        private Inventory inventory;
        private Holder(UUID player, String viewLine) { this.player = player; this.viewLine = viewLine; }
        @Override public Inventory getInventory() { return inventory; }
    }
}

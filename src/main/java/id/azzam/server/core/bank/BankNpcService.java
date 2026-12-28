package id.azzam.server.core.bank;

import id.azzam.server.core.economy.VaultBridge;
import id.azzam.server.core.npc.NpcDialogueMenuService;
import id.azzam.server.core.npc.NpcLocationStore;
import id.azzam.server.core.npc.NpcPresentationService;
import id.azzam.server.core.npc.NpcSpawnLocation;
import id.azzam.server.core.quest.QuestService;
import id.azzam.server.core.util.RupiahFormatter;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;

/** Bank-account Banker NPC; account opening requires a cash fee and completed quest progress. */
public final class BankNpcService implements Listener {
    private final JavaPlugin plugin;
    private final BankService bank;
    private final QuestService quests;
    private final VaultBridge economy;
    private final BankMenuService bankMenus;
    private final NpcDialogueMenuService dialogueMenus;
    private final NpcLocationStore npcLocations;
    private final NamespacedKey npcKey;

    public BankNpcService(JavaPlugin plugin, BankService bank, QuestService quests, VaultBridge economy,
                          BankMenuService bankMenus, NpcDialogueMenuService dialogueMenus,
                          NpcLocationStore npcLocations) {
        this.plugin = plugin;
        this.bank = bank;
        this.quests = quests;
        this.economy = economy;
        this.bankMenus = bankMenus;
        this.dialogueMenus = dialogueMenus;
        this.npcLocations = npcLocations;
        this.npcKey = new NamespacedKey(plugin, "bank-account-npc");
    }

    /** Staff placement also commits the exact location to plugins/AzzamCore/npc.yml. */
    public boolean spawn(Player staff, String displayName) {
        String configuredName = plugin.getConfig().getString("bank.npc-name", "Banker");
        // Changed: migrate the previous generated fantasy title to the plain role name requested for the Banker NPC.
        if (configuredName == null || configuredName.isBlank() || configuredName.equalsIgnoreCase("Aurelius, the Vaultkeeper")) {
            configuredName = "Banker";
            plugin.getConfig().set("bank.npc-name", configuredName);
            plugin.saveConfig();
        }
        String name = displayName == null || displayName.isBlank() ? configuredName : displayName.trim();
        // Changed: place the NPC in front of the administrator instead of inside their player model/camera.
        Location placement = NpcSpawnLocation.inFront(staff.getLocation());
        if (placement == null) {
            staff.sendMessage(prefix() + ChatColor.RED + "No safe, grounded space was found in front of you. Move to an open area and try again.");
            return false;
        }
        Villager villager = createOrRestoreNpc(placement, name);
        if (villager == null || !npcLocations.save("banker", placement, name)) {
            if (villager != null) villager.remove();
            staff.sendMessage(prefix() + ChatColor.RED + "The Banker location could not be saved. The previous saved location was kept.");
            return false;
        }
        plugin.getConfig().set("bank.npc-name", name);
        plugin.saveConfig();
        // Changed: only after the new position is durable do we remove older tagged Banker entities.
        removeTaggedEntities(villager);
        staff.sendMessage(prefix() + "Banker placed in front of you and saved to npc.yml: " + name + ".");
        // Changed: delayed validity check reports when another plugin removes a freshly spawned NPC after the spawn event.
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!villager.isValid() || villager.isDead()) {
                staff.sendMessage(prefix() + ChatColor.RED + "The Banker was removed immediately after spawning. Check entity-cleanup plugins and server logs.");
                plugin.getLogger().warning("Banker NPC " + villager.getUniqueId() + " became invalid immediately after placement.");
            }
        }, 2L);
        return true;
    }

    /** Recreates the configured Banker after restart, using npc.yml as the source of truth. */
    public void restoreConfiguredNpc() {
        NpcLocationStore.StoredNpc saved = npcLocations.get("banker");
        if (saved == null) return;
        Location location = saved.location();
        location.getChunk().load();
        String name = saved.displayName();
        // Changed: migrate old generated/personalized labels to the ordinary Banker role name without moving the NPC.
        if (name.isBlank() || name.equalsIgnoreCase("Aurelius, the Vaultkeeper")) {
            name = "Banker";
            npcLocations.save("banker", location, name);
        }
        Villager villager = createOrRestoreNpc(location, name);
        if (villager == null) plugin.getLogger().warning("Could not restore Banker NPC at its saved npc.yml location.");
        else removeTaggedEntities(villager); // Changed: replace stale tagged Bankers so every restart leaves exactly one persisted Banker.
    }

    private Villager createOrRestoreNpc(Location location, String name) {
        try {
            location.getChunk().load();
            // Changed: configure metadata/PDC/anti-despawn flags inside Paper's spawn callback before spawn listeners run.
            return location.getWorld().spawn(location, Villager.class, villager -> {
                NpcPresentationService.configure(villager);
                villager.setMetadata("NPC", new FixedMetadataValue(plugin, true));
                villager.setCustomNameVisible(true);
                villager.customName(LegacyComponentSerializer.legacyAmpersand().deserialize(
                        plugin.getConfig().getString("bank.npc-display-format", "&6&l") + name));
                villager.getPersistentDataContainer().set(npcKey, PersistentDataType.STRING, "banker");
            });
        } catch (RuntimeException error) {
            plugin.getLogger().warning("Could not spawn Banker NPC: " + error.getMessage());
            return null;
        }
    }

    /** Removes tagged Banker entities and clears only the Banker entry in npc.yml. */
    public int removeAll() {
        // Changed: commit the saved-location removal first so a failed disk write cannot resurrect a deliberately removed Banker.
        if (!npcLocations.clear("banker")) {
            plugin.getLogger().warning("Could not clear the saved Banker location from npc.yml; leaving the live NPC untouched.");
            return -1;
        }
        return removeTaggedEntities(null);
    }

    // Changed: recognize the previous internal `bank` tag during migration so replaced Banker entities are not left behind.
    private boolean isBankerNpc(Villager villager) {
        String reference = villager.getPersistentDataContainer().get(npcKey, PersistentDataType.STRING);
        return "banker".equalsIgnoreCase(reference) || "bank".equalsIgnoreCase(reference);
    }

    private int removeTaggedEntities(Villager keep) {
        int removed = 0;
        for (var world : Bukkit.getWorlds()) {
            for (Villager villager : world.getEntitiesByClass(Villager.class)) {
                if (isBankerNpc(villager) && villager != keep) {
                    villager.remove();
                    removed++;
                }
            }
        }
        return removed;
    }

    /** Left-clicking a tagged Banker opens the GUI; the hit itself is always canceled and deals no damage. */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = false)
    public void onBankerLeftClick(PrePlayerAttackEntityEvent event) {
        if (!(event.getAttacked() instanceof Villager villager) || !isBankerNpc(villager)) return;
        event.setCancelled(true);
        openBankDialogue(event.getPlayer());
    }

    /** Changed: right-click remains harmless but no longer opens the NPC; Bedrock players use the familiar attack/left-click action. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onBankerRightClick(PlayerInteractEntityEvent event) {
        if (event.getRightClicked() instanceof Villager villager && isBankerNpc(villager)) {
            event.setCancelled(true);
        }
    }

    // Changed: /bank reuses the same account-creation flow as the Banker NPC, so unopened accounts never see management controls.
    public void openBankDialogue(Player player) {
        if (bank.hasAccount(player.getUniqueId())) {
            dialogueMenus.open(player, "Azzam Bank", List.of(
                    new NpcDialogueMenuService.Page("Welcome back", List.of(
                            "Your personal bank account is active.",
                            "Manage your stored Rupiah and cash from here."))),
                    "&a&lManage my bank account", ignored -> bankMenus.open(player));
            return;
        }

        int requiredQuests = Math.max(0, plugin.getConfig().getInt("bank.account-required-quests", 2));
        int completedQuests = quests.completedQuestCount(player.getUniqueId());
        long openingFee = Math.max(0L, plugin.getConfig().getLong("bank.account-opening-fee", 2_000L));
        try {
            long cash = Math.max(0L, (long) Math.floor(economy.balance(player)));
            boolean eligible = BankAccountUnlockPolicy.canOpen(cash, completedQuests, openingFee, requiredQuests);
            // Changed: the Banker only reports the quest count gate; it never lists or opens the other NPCs' quests.
            List<String> status = List.of(
                    "&7One-time opening fee: &f" + RupiahFormatter.format(openingFee),
                    "&7Completed quests: &f" + completedQuests + "/" + requiredQuests,
                    "&7Your spendable cash: &f" + RupiahFormatter.format(cash),
                    eligible ? "&aYou meet the account requirements." : "&eMeet the requirements and return here.");
            java.util.function.Consumer<Player> nextAction = eligible
                    ? ignored -> openAccount(player, openingFee, requiredQuests) : null;
            dialogueMenus.open(player, "Azzam Bank", List.of(
                    new NpcDialogueMenuService.Page("Open a bank account", List.of(
                            "I can create a personal bank account for you.",
                            "Your bank balance is stored separately from spendable cash.")),
                    new NpcDialogueMenuService.Page("Account requirements", status)),
                    eligible ? "&a&lCreate my bank account" : "&e&lRequirements not met", nextAction);
        } catch (ReflectiveOperationException error) {
            plugin.getLogger().warning("Bank account eligibility check failed for " + player.getUniqueId() + ": " + error.getMessage());
            dialogueMenus.open(player, "Azzam Bank", List.of(
                    new NpcDialogueMenuService.Page("Account unavailable", List.of(
                            "I could not read your cash balance right now.",
                            "Please try again in a moment."))), "&e&lContinue", null);
        }
    }

    private void openAccount(Player player, long openingFee, int requiredQuests) {
        if (!player.isOnline()) return;
        if (bank.hasAccount(player.getUniqueId())) {
            bankMenus.open(player);
            return;
        }
        int completedQuests = quests.completedQuestCount(player.getUniqueId());
        try {
            double cash = economy.balance(player);
            // Changed: re-check both unlock requirements immediately before charging, preventing stale GUI eligibility from bypassing the rule.
            if (!BankAccountUnlockPolicy.canOpen(cash, completedQuests, openingFee, requiredQuests)) {
                openBankDialogue(player);
                return;
            }
            if (openingFee > 0 && !economy.withdraw(player, openingFee)) {
                showAccountResult(player, "Payment could not be collected", "No money was removed. Please try again.", null);
                return;
            }
            if (!bank.createAccount(player.getUniqueId())) {
                if (openingFee > 0 && !economy.depositBankWithdrawal(player, openingFee)) {
                    plugin.getLogger().severe("URGENT: bank account creation failed and opening-fee refund failed for " + player.getUniqueId());
                }
                showAccountResult(player, "Account creation failed", "The opening fee was refunded where possible. Contact staff if this continues.", null);
                return;
            }
            String overflow = bank.balance(player.getUniqueId()) > 0
                    ? "Pending cash-cap overflow was also transferred: " + RupiahFormatter.format((long) bank.balance(player.getUniqueId())) + "."
                    : "You can now deposit and withdraw your Rupiah.";
            showAccountResult(player, "Your bank account is active", overflow, ignored -> bankMenus.open(player));
        } catch (ReflectiveOperationException error) {
            plugin.getLogger().warning("Bank account opening failed for " + player.getUniqueId() + ": " + error.getMessage());
            showAccountResult(player, "Account unavailable", "I could not complete the request. Please contact staff.", null);
        }
    }

    private void showAccountResult(Player player, String heading, String detail,
                                   java.util.function.Consumer<Player> onContinue) {
        dialogueMenus.open(player, "Azzam Bank", List.of(
                new NpcDialogueMenuService.Page(heading, List.of(detail))), "&a&lManage my bank account", onContinue);
    }

    private String prefix() {
        return ChatColor.translateAlternateColorCodes('&',
                plugin.getConfig().getString("messages.action-prefixes.economy", "&f[&fAzzamEconomy&f] &r"));
    }
}

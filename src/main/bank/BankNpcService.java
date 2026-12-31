package azzam.core.bank;


import azzam.core.economy.VaultBridge;
import azzam.core.npc.NpcDialogueMenuService;
import azzam.core.npc.NpcLocationStore;
import azzam.core.npc.NpcPresentationService;
import azzam.core.npc.NpcSpawnLocation;
import azzam.core.quest.QuestService;
import azzam.core.util.RupiahFormatter;
import org.bukkit.Bukkit;
import azzam.core.util.MiniMessageText;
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
        // migrate the previous generated fantasy title to the plain role name requested for the Banker NPC. this migration changes the role label only; I am not moving someone’s carefully placed banker during cosmetic cleanup.
        if (configuredName == null || configuredName.isBlank() || configuredName.equalsIgnoreCase("Aurelius, the Vaultkeeper")) {
            configuredName = "Banker";
            plugin.getConfig().set("bank.npc-name", configuredName);
            plugin.saveConfig();
        }
        String name = displayName == null || displayName.isBlank() ? configuredName : displayName.trim();
        // place the NPC in front of the administrator instead of inside their player model/camera. A freshly spawned entity can still be removed by another plugin; I check reality instead of trusting its display name.
        Location placement = NpcSpawnLocation.inFront(staff.getLocation());
        if (placement == null) {
            MiniMessageText.send(staff, prefix() + "<red>No safe, grounded space was found in front of you. Move to an open area and try again.");
            return false;
        }
        Villager villager = createOrRestoreNpc(placement, name);
        if (villager == null || !npcLocations.save("banker", placement, name)) {
            if (villager != null) villager.remove();
            MiniMessageText.send(staff, prefix() + "<red>The Banker location could not be saved. The previous saved location was kept.");
            return false;
        }
        plugin.getConfig().set("bank.npc-name", name);
        plugin.saveConfig();
        // i remove older tagged Banker entities only after the new position is durable. a half-written record is a particularly nasty way to lose somebody’s data.
        removeTaggedEntities(villager);
        MiniMessageText.send(staff, prefix() + "Banker placed in front of you and saved. " + name + ".");
        // recheck the entity after other spawn listeners have run; a persistent tag proves identity, not continued existence. Bukkit metadata is not resurrection insurance; another plugin can still delete the thing before the player ever sees it.
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!villager.isValid() || villager.isDead()) {
                MiniMessageText.send(staff, prefix() + "<red>The Banker was removed immediately after spawning. Check entity-cleanup plugins and server logs.");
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
        // migrate old generated labels to the ordinary Banker role without moving the NPC. I leave saved coordinates alone; cosmetic cleanup is not a moving service.
        if (name.isBlank() || name.equalsIgnoreCase("Aurelius, the Vaultkeeper")) {
            name = "Banker";
            npcLocations.save("banker", location, name);
        }
        Villager villager = createOrRestoreNpc(location, name);
        if (villager == null) plugin.getLogger().warning("Could not restore Banker NPC at its saved npc.yml location.");
        else removeTaggedEntities(villager); // replace stale tagged Bankers so every restart leaves exactly one persisted Banker. duplicates are not extra customer service; they are two entities competing to own one coordinate.
    }

    private Villager createOrRestoreNpc(Location location, String name) {
        try {
            location.getChunk().load();
            // set metadata, PDC, and anti-despawn flags inside Paper's spawn callback, before other plugins inspect the entity. miss this timing and you get a tuff little bug: the NPC exists, but every listener sees a stranger.
            return location.getWorld().spawn(location, Villager.class, villager -> {
                NpcPresentationService.configure(villager);
                villager.setMetadata("NPC", new FixedMetadataValue(plugin, true));
                villager.setCustomNameVisible(true);
                // the NPC name format accepts MiniMessage and remains compatible with old ampersand config values. this is a local workaround for a narrow compatibility seam, not an invitation to spread the same hackery everywhere.
                villager.customName(MiniMessageText.parse(plugin.getConfig().getString("bank.npc-display-format", "<gold><bold>") + name));
                villager.getPersistentDataContainer().set(npcKey, PersistentDataType.STRING, "banker");
            });
        } catch (RuntimeException error) {
            plugin.getLogger().warning("Could not spawn Banker NPC: " + error.getMessage());
            return null;
        }
    }

    /** Removes tagged Banker entities and clears only the Banker entry in npc.yml. */
    public int removeAll() {
        // persist the location removal before deleting the live Banker. if storage refuses the change, the entity stays put; a reboot does not get to overrule the administrator because a file write had a bad day.
        if (!npcLocations.clear("banker")) {
            plugin.getLogger().warning("Could not clear the saved Banker location from npc.yml; leaving the live NPC untouched.");
            return -1;
        }
        return removeTaggedEntities(null);
    }

    // recognize the old `bank` tag during migration so replaced Banker entities can be removed. I keep the tag reader because abandoned NPCs make remarkably stubborn tenants.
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

    /** right-click remains harmless but no longer opens the NPC; Bedrock players use the familiar attack/left-click action. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onBankerRightClick(PlayerInteractEntityEvent event) {
        if (event.getRightClicked() instanceof Villager villager && isBankerNpc(villager)) {
            event.setCancelled(true);
        }
    }

    // /bank reuses the same account-creation flow as the Banker NPC, so unopened accounts never see management controls. two onboarding flows would drift apart the first time one gets a fix and the other gets forgotten.
    public void openBankDialogue(Player player) {
        if (bank.hasAccount(player.getUniqueId())) {
            dialogueMenus.open(player, "Azzam Bank", List.of(
                    new NpcDialogueMenuService.Page("Welcome back", List.of(
                            "Your personal bank account is active.",
                            "Manage your stored Rupiah and cash from here."))),
                    "<green><bold>Manage my bank account", ignored -> bankMenus.open(player));
            return;
        }

        int requiredQuests = Math.max(0, plugin.getConfig().getInt("bank.account-required-quests", 2));
        int completedQuests = quests.completedQuestCount(player.getUniqueId());
        long openingFee = Math.max(0L, plugin.getConfig().getLong("bank.account-opening-fee", 2_000L));
        try {
            long cash = Math.max(0L, (long) Math.floor(economy.balance(player)));
            boolean eligible = BankAccountUnlockPolicy.canOpen(cash, completedQuests, openingFee, requiredQuests);
            // the Banker only reports the quest count gate; it never lists or opens the other NPCs' quests. the poor NPC is here to handle money, not become an underpaid quest receptionist.
            List<String> status = List.of(
                    "<gray>One-time opening fee: <white>" + RupiahFormatter.format(openingFee),
                    "<gray>Completed quests: <white>" + completedQuests + "/" + requiredQuests,
                    "<gray>Your spendable cash: <white>" + RupiahFormatter.format(cash),
                    eligible ? "<green>You meet the account requirements." : "<yellow>Meet the requirements and return here.");
            java.util.function.Consumer<Player> nextAction = eligible
                    ? ignored -> openAccount(player, openingFee, requiredQuests) : null;
            dialogueMenus.open(player, "Azzam Bank", List.of(
                    new NpcDialogueMenuService.Page("Open a bank account", List.of(
                            "I can create a personal bank account for you.",
                            "Your bank balance is stored separately from spendable cash.")),
                    new NpcDialogueMenuService.Page("Account requirements", status)),
                    eligible ? "<green><bold>Create my bank account" : "<yellow><bold>Requirements not met", nextAction);
        } catch (ReflectiveOperationException error) {
            plugin.getLogger().warning("Bank account eligibility check failed for " + player.getUniqueId() + ": " + error.getMessage());
            dialogueMenus.open(player, "Azzam Bank", List.of(
                    new NpcDialogueMenuService.Page("Account unavailable", List.of(
                            "I could not read your cash balance right now.",
                            "Please try again in a moment."))), "<yellow><bold>Continue", null);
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
            // re-check both unlock requirements immediately before charging, preventing stale GUI eligibility from bypassing the rule. a green button is not a signed permission slip; I check the conditions again before the debit.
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
                new NpcDialogueMenuService.Page(heading, List.of(detail))), "<green><bold>Manage my bank account", onContinue);
    }

    private String prefix() {
        return plugin.getConfig().getString("messages.action-prefixes.economy", "<white>[AzzamEconomy] <reset>");
    }
}

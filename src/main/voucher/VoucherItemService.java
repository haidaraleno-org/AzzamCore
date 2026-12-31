package azzam.core.voucher;


import azzam.core.storage.AtomicYamlStore;
import azzam.core.util.RupiahFormatter;
import azzam.core.util.MiniMessageText;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Physical paper vouchers with persistent offline delivery and one-time PDC-backed redemption. */
public final class VoucherItemService implements Listener {
    public record GiveResult(boolean success, String message, String code) {}

    private final JavaPlugin plugin;
    private final VoucherService vouchers;
    private final AtomicYamlStore pendingStore;
    private final YamlConfiguration pending;
    private final NamespacedKey codeKey;
    private final NamespacedKey kindKey;

    public VoucherItemService(JavaPlugin plugin, VoucherService vouchers, AtomicYamlStore pendingStore) throws IOException {
        this.plugin = plugin;
        this.vouchers = vouchers;
        this.pendingStore = pendingStore;
        this.pending = pendingStore.load();
        this.codeKey = new NamespacedKey(plugin, "physical-voucher-code");
        this.kindKey = new NamespacedKey(plugin, "physical-voucher-kind");
    }

    /** Issue the server-side single-use record first, then deliver a bound item or durable next-login queue entry. */
    public synchronized GiveResult give(OfflinePlayer target, String kind, String value, String issuer) {
        if (target == null || target.getUniqueId() == null) return new GiveResult(false, "Unknown voucher recipient.", null);
        // normalize the voucher kind once before branching; messy input should not leak into every comparison.
        String voucherKindAfterCleanup = kind == null ? "" : kind.toLowerCase(java.util.Locale.ROOT);
        VoucherService.IssueResult issued;
        String displayValue;
        try {
            if (voucherKindAfterCleanup.equals("cash-voucher") || voucherKindAfterCleanup.equals("gems-voucher")) {
                // this amount came from the voucher's encoded value; do not mistake it for an item stack count.
                long voucherCashValue = Long.parseLong(value);
                if (voucherCashValue < 1L) return new GiveResult(false, "Voucher value must be positive.", null);
                boolean cash = voucherKindAfterCleanup.equals("cash-voucher");
                issued = vouchers.issue(cash ? "rupiah" : "gems", voucherCashValue, "30d", issuer);
                displayValue = cash ? RupiahFormatter.format(voucherCashValue) : voucherCashValue + " Gems";
            } else if (voucherKindAfterCleanup.equals("rank-voucher")) {
                issued = vouchers.issueRank(value, "30d", issuer, false);
                displayValue = value.toUpperCase(java.util.Locale.ROOT) + " rank upgrade";
            } else if (voucherKindAfterCleanup.equals("crate-key-voucher")) {
                String[] parts = value.split(":", 2);
                // the key count is parsed from the reward payload; malformed counts should fail before any crate API call. I validate it before reaching the provider, because asking CrazyCrates to interpret junk is a stupid way to learn about its error handling.
                long crateKeyQuantity = parts.length == 2 ? Long.parseLong(parts[1]) : 1L;
                issued = vouchers.issueCrateKey(parts[0], crateKeyQuantity, "30d", issuer);
                displayValue = parts[0].toUpperCase(java.util.Locale.ROOT) + " crate key ×" + crateKeyQuantity;
            } else if (voucherKindAfterCleanup.equals("reward-voucher")) {
                issued = vouchers.issueReward(value, "30d", issuer);
                displayValue = value;
            } else {
                return new GiveResult(false, "Use cash-voucher, gems-voucher, rank-voucher, crate-key-voucher, or reward-voucher.", null);
            }
        } catch (NumberFormatException invalid) {
            return new GiveResult(false, "Cash/Gems voucher values must be whole numbers; rank vouchers use a premium rank ID.", null);
        }
        if (issued.code() == null) return new GiveResult(false, issued.message(), null);

        // this online handle is only for immediate delivery; the pending record still owns offline delivery.
        Player recipientOnlineNow = target.getPlayer();
        if (recipientOnlineNow != null && recipientOnlineNow.isOnline()) {
            deliverItem(recipientOnlineNow, issued.code(), voucherKindAfterCleanup, displayValue);
            return new GiveResult(true, "Delivered " + voucherKindAfterCleanup + " to " + recipientOnlineNow.getName() + ".", issued.code());
        }

        String entry = "deliveries." + target.getUniqueId() + "." + issued.code() + ".";
        pending.set(entry + "kind", voucherKindAfterCleanup);
        pending.set(entry + "display-value", displayValue);
        pending.set(entry + "status", "PENDING");
        pending.set(entry + "issued-at", Instant.now().toString());
        try {
            pendingStore.save(pending);
            return new GiveResult(true, "Voucher queued for " + safeName(target) + "; it will be delivered on their next login.", issued.code());
        } catch (IOException error) {
            // revoke the new server-side code if its offline delivery record cannot be saved. I will not leave a redeemable voucher dangling in memory.
            try { vouchers.revoke(issued.code(), "DELIVERY-QUEUE-ROLLBACK"); } catch (IOException ignored) { }
            plugin.getLogger().severe("Could not queue offline voucher delivery for " + target.getUniqueId() + ": " + error.getMessage());
            return new GiveResult(false, "The offline delivery could not be saved; the voucher was revoked where possible.", null);
        }
    }

    @EventHandler
    public synchronized void onJoin(PlayerJoinEvent event) {
        String base = "deliveries." + event.getPlayer().getUniqueId();
        ConfigurationSection section = pending.getConfigurationSection(base);
        if (section == null) return;
        for (String code : section.getKeys(false)) {
            String entry = base + "." + code + ".";
            String status = pending.getString(entry + "status", "");
            if (status.equals("DELIVERING")) {
                plugin.getLogger().severe("Voucher delivery " + code + " is locked in DELIVERING state; it was not automatically retried to prevent duplicate items.");
                continue;
            }
            if (!status.equals("PENDING")) continue;
            // lock the delivery durably before adding the item; interrupted delivery cannot duplicate a voucher on a later join. duplicate paper is a security fuck-up, not a harmless inventory blemish; it is effectively a second bearer token.
            pending.set(entry + "status", "DELIVERING");
            if (!savePending()) return;
            String kind = pending.getString(entry + "kind", "cash-voucher");
            String displayValue = pending.getString(entry + "display-value", "Voucher");
            deliverItem(event.getPlayer(), code, kind, displayValue);
            pending.set(entry + "status", "DELIVERED");
            pending.set(entry + "delivered-at", Instant.now().toString());
            if (!savePending()) {
                plugin.getLogger().severe("Voucher item " + code + " was delivered but the final queue state could not be saved; it remains locked to prevent duplicates.");
                return;
            }
        }
    }

    @EventHandler
    public void onVoucherUse(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND
                || (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK)) return;
        ItemStack held = event.getItem();
        String code = readCode(held);
        if (code == null) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        // consume physical voucher paper only after VoucherService confirms the one-time claim. The paper is a receipt, not the ledger; I do not let stationery make the final decision.
        vouchers.redeem(player, code).whenComplete((result, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (error != null || result == null) {
                MiniMessageText.send(player, "<red>Voucher redemption failed. The paper was kept; contact staff if this continues.");
                return;
            }
            if (!result.success()) {
                MiniMessageText.send(player, "<red>" + result.message());
                return;
            }
            removeOne(player.getInventory(), code);
            player.updateInventory();
            MiniMessageText.send(player, "<green>" + result.message());
        }));
    }

    private void deliverItem(Player player, String code, String kind, String displayValue) {
        ItemStack item = createItem(code, kind, displayValue);
        // these are the leftovers the inventory could not fit; addItem is allowed to leave a remainder, and pretending otherwise is how items vanish into thin air. I am not gaslighting the inventory.
        Map<Integer, ItemStack> inventoryOverflowDregs = player.getInventory().addItem(item);
        for (ItemStack extra : inventoryOverflowDregs.values()) player.getWorld().dropItemNaturally(player.getLocation(), extra);
    }

    private ItemStack createItem(String code, String kind, String displayValue) {
        ItemStack item = new ItemStack(Material.PAPER);
        ItemMeta meta = item.getItemMeta();
        String title = switch (kind) {
            case "rank-voucher" -> "<light_purple><bold>Rank Voucher";
            case "gems-voucher" -> "<aqua><bold>Gems Voucher";
            // give each physical voucher kind a distinct appearance while retaining the same PDC-backed one-use ledger. the paper design may change; the redemption rules do not.
            case "crate-key-voucher" -> "<gold><bold>Crate Key Voucher";
            case "reward-voucher" -> "<green><bold>Reward Voucher";
            default -> "<gold><bold>Cash Voucher";
        };
        // physical voucher names and lore render as Adventure components instead of raw legacy color strings. I am not installing a second colour parser just to decorate one piece of paper.
        meta.displayName(MiniMessageText.parse(title));
        meta.lore(java.util.List.of(
                MiniMessageText.parse("<gray>Value: <white>" + displayValue),
                MiniMessageText.parse("<yellow>Right-click to redeem this voucher."),
                MiniMessageText.parse("<dark_gray>Single-use • Server-authenticated")));
        // use an enchantment glint to distinguish genuine cash, rank, and Gems vouchers from ordinary paper. the glow is cosmetic; the PDC code and ledger are the actual credentials. shiny paper is not a security system.
        meta.addEnchant(Enchantment.UNBREAKING, 1, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        meta.getPersistentDataContainer().set(codeKey, PersistentDataType.STRING, code);
        meta.getPersistentDataContainer().set(kindKey, PersistentDataType.STRING, kind);
        item.setItemMeta(meta);
        return item;
    }

    private String readCode(ItemStack item) {
        if (item == null || item.getType() != Material.PAPER || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(codeKey, PersistentDataType.STRING);
    }

    private void removeOne(PlayerInventory inventory, String code) {
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (code.equals(readCode(item))) {
                int amount = item.getAmount();
                if (amount <= 1) inventory.setItem(slot, null);
                else item.setAmount(amount - 1);
                return;
            }
        }
    }

    private boolean savePending() {
        try { pendingStore.save(pending); return true; }
        catch (IOException error) { plugin.getLogger().severe("Could not save pending physical voucher deliveries: " + error.getMessage()); return false; }
    }

    private static String safeName(OfflinePlayer player) {
        return player.getName() == null ? player.getUniqueId().toString() : player.getName();
    }
}

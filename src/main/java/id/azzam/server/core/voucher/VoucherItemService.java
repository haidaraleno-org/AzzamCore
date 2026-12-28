package id.azzam.server.core.voucher;

import id.azzam.server.core.storage.AtomicYamlStore;
import id.azzam.server.core.util.RupiahFormatter;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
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
        String normalized = kind == null ? "" : kind.toLowerCase(java.util.Locale.ROOT);
        VoucherService.IssueResult issued;
        String displayValue;
        try {
            if (normalized.equals("cash-voucher") || normalized.equals("gems-voucher")) {
                long amount = Long.parseLong(value);
                if (amount < 1L) return new GiveResult(false, "Voucher value must be positive.", null);
                boolean cash = normalized.equals("cash-voucher");
                issued = vouchers.issue(cash ? "rupiah" : "gems", amount, "30d", issuer);
                displayValue = cash ? RupiahFormatter.format(amount) : amount + " Gems";
            } else if (normalized.equals("rank-voucher")) {
                issued = vouchers.issueRank(value, "30d", issuer, false);
                displayValue = value.toUpperCase(java.util.Locale.ROOT) + " rank upgrade";
            } else if (normalized.equals("crate-key-voucher")) {
                String[] parts = value.split(":", 2);
                long keyAmount = parts.length == 2 ? Long.parseLong(parts[1]) : 1L;
                issued = vouchers.issueCrateKey(parts[0], keyAmount, "30d", issuer);
                displayValue = parts[0].toUpperCase(java.util.Locale.ROOT) + " crate key ×" + keyAmount;
            } else if (normalized.equals("reward-voucher")) {
                issued = vouchers.issueReward(value, "30d", issuer);
                displayValue = value;
            } else {
                return new GiveResult(false, "Use cash-voucher, gems-voucher, rank-voucher, crate-key-voucher, or reward-voucher.", null);
            }
        } catch (NumberFormatException invalid) {
            return new GiveResult(false, "Cash/Gems voucher values must be whole numbers; rank vouchers use a premium rank ID.", null);
        }
        if (issued.code() == null) return new GiveResult(false, issued.message(), null);

        Player online = target.getPlayer();
        if (online != null && online.isOnline()) {
            deliverItem(online, issued.code(), normalized, displayValue);
            return new GiveResult(true, "Delivered " + normalized + " to " + online.getName() + ".", issued.code());
        }

        String entry = "deliveries." + target.getUniqueId() + "." + issued.code() + ".";
        pending.set(entry + "kind", normalized);
        pending.set(entry + "display-value", displayValue);
        pending.set(entry + "status", "PENDING");
        pending.set(entry + "issued-at", Instant.now().toString());
        try {
            pendingStore.save(pending);
            return new GiveResult(true, "Voucher queued for " + safeName(target) + "; it will be delivered on their next login.", issued.code());
        } catch (IOException error) {
            // Changed: revoke the orphaned server-side code if its offline delivery could not be persisted.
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
            // Changed: lock the delivery durably before adding the item; interrupted delivery cannot duplicate a voucher on a later join.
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
        // Changed: physical voucher redemption consumes the paper only after VoucherService confirms a successful one-time claim.
        vouchers.redeem(player, code).whenComplete((result, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (error != null || result == null) {
                player.sendMessage(ChatColor.RED + "Voucher redemption failed. The paper was kept; contact staff if this continues.");
                return;
            }
            if (!result.success()) {
                player.sendMessage(ChatColor.RED + result.message());
                return;
            }
            removeOne(player.getInventory(), code);
            player.updateInventory();
            player.sendMessage(ChatColor.GREEN + result.message());
        }));
    }

    private void deliverItem(Player player, String code, String kind, String displayValue) {
        ItemStack item = createItem(code, kind, displayValue);
        Map<Integer, ItemStack> overflow = player.getInventory().addItem(item);
        for (ItemStack extra : overflow.values()) player.getWorld().dropItemNaturally(player.getLocation(), extra);
    }

    private ItemStack createItem(String code, String kind, String displayValue) {
        ItemStack item = new ItemStack(Material.PAPER);
        ItemMeta meta = item.getItemMeta();
        String title = switch (kind) {
            case "rank-voucher" -> "&d&lRank Voucher";
            case "gems-voucher" -> "&b&lGems Voucher";
            // Build 13: new physical voucher kinds are visually distinct but retain the same PDC-backed one-use ledger flow.
            case "crate-key-voucher" -> "&6&lCrate Key Voucher";
            case "reward-voucher" -> "&a&lReward Voucher";
            default -> "&6&lCash Voucher";
        };
        meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', title));
        meta.setLore(java.util.List.of(
                ChatColor.GRAY + "Value: " + ChatColor.WHITE + displayValue,
                ChatColor.YELLOW + "Right-click to redeem this voucher.",
                ChatColor.DARK_GRAY + "Single-use • Server-authenticated"));
        // Changed: an enchantment glint makes genuine Azzam cash/rank/Gems vouchers visually distinct from ordinary paper.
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

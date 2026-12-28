package id.azzam.server.core.bank;

import id.azzam.server.core.economy.VaultBridge;
import id.azzam.server.core.achievement.AchievementService;
import id.azzam.server.core.util.RupiahFormatter;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.UUID;

/** GUI for moving Rupiah between spendable Vault cash and the separate persistent bank ledger. */
public final class BankMenuService implements Listener {
    private static final String TITLE = "Azzam Bank";
    private final JavaPlugin plugin;
    private final VaultBridge economy;
    private final BankService bank;
    private final long cashCap;
    private AchievementService achievements;

    public BankMenuService(JavaPlugin plugin, VaultBridge economy, BankService bank, long cashCap) {
        this.plugin = plugin;
        this.economy = economy;
        this.bank = bank;
        this.cashCap = cashCap;
    }

    // Changed: bank transaction achievements are recorded only after the money movement is durable.
    public void setAchievementService(AchievementService service) { this.achievements = service; }

    public void open(Player player) {
        // Changed: never display bank-management controls until the separate bank account has actually been created.
        if (!bank.hasAccount(player.getUniqueId())) {
            message(player, "Your bank account is not open yet. Use /bank to see the account-creation steps.");
            return;
        }
        try {
            double cash = economy.balance(player);
            double saved = bank.balance(player.getUniqueId());
            Holder holder = new Holder(player.getUniqueId());
            // Changed: use four rows so common transfers and custom-amount actions have dedicated, Bedrock-friendly slots.
            Inventory inventory = Bukkit.createInventory(holder, 36, TITLE);
            holder.inventory = inventory;
            fill(inventory);
            inventory.setItem(10, item(Material.PAPER, "&bDeposit custom amount", List.of("&7Choose the amount in chat.", "&eClick to prepare /bank deposit.")));
            inventory.setItem(11, item(Material.HOPPER, "&aDeposit all cash", List.of("&7Cash: &f" + RupiahFormatter.format((long) cash), "&7Move spendable cash into your bank.")));
            String createdAt = bank.accountCreatedAt(player.getUniqueId());
            inventory.setItem(13, item(Material.GOLD_INGOT, "&6Account overview", List.of(
                    "&7Account status: &aActive",
                    "&7Opened: &f" + (createdAt.isBlank() ? "Existing account" : createdAt),
                    "&7Spendable cash: &f" + RupiahFormatter.format((long) cash),
                    "&7Saved balance: &a" + RupiahFormatter.format((long) saved),
                    "&7Cash wallet limit: &f" + RupiahFormatter.format(cashCap),
                    "&7Pending overflow: &f" + RupiahFormatter.format((long) bank.pendingOverflow(player.getUniqueId())),
                    "&7Combat debt: &f" + RupiahFormatter.format((long) bank.debtBalance(player.getUniqueId())),
                    "&8Bank savings are separate from spendable cash.")));
            inventory.setItem(14, item(Material.PAPER, "&eWithdraw custom amount", List.of("&7Choose the amount in chat.", "&eClick to prepare /bank withdraw.")));
            inventory.setItem(15, item(Material.GOLD_NUGGET, "&eWithdraw Rp 1.000", List.of("&7Withdraw from your bank to cash.")));
            inventory.setItem(16, item(Material.GOLD_BLOCK, "&eWithdraw Rp 10.000", List.of("&7Withdraw from your bank to cash.")));
            inventory.setItem(17, item(Material.CHEST, "&eWithdraw maximum", List.of("&7Withdraw as much as the cash limit allows.")));
            inventory.setItem(4, item(Material.WRITABLE_BOOK, "&bBank services", List.of(
                    "&7Deposit and withdraw spendable Rupiah.",
                    "&7Transfer saved Rupiah to another open bank account.",
                    "&7Both players must have an open bank account.",
                    "&8Bank transfers are separate from /paycash and its daily limit.")));
            // Changed: prepare custom transfers through chat so both Java and Bedrock inventory clients can use the feature.
            inventory.setItem(22, item(Material.ENDER_CHEST, "&dBank Transfer", List.of(
                    "&7Send saved Rupiah directly to another bank.",
                    "&7Recipient must be online and have an open account.",
                    "&eClick to prepare /bank transfer.")));
            player.openInventory(inventory);
        } catch (ReflectiveOperationException error) {
            message(player, "Your bank account could not be loaded.");
            plugin.getLogger().warning("Could not open bank for " + player.getUniqueId() + ": " + error.getMessage());
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || !holder.player.equals(player.getUniqueId())
                || event.getClickedInventory() != event.getView().getTopInventory()) return;
        switch (event.getRawSlot()) {
            case 10 -> { suggest(player, "/bank deposit ", "Enter the amount to deposit"); return; }
            case 11 -> depositAll(player);
            case 14 -> { suggest(player, "/bank withdraw ", "Enter the amount to withdraw"); return; }
            case 15 -> withdrawButton(player, 1_000L);
            case 16 -> withdrawButton(player, 10_000L);
            case 17 -> withdrawButton(player, Long.MAX_VALUE);
            case 22 -> { suggest(player, "/bank transfer ", "Enter an online recipient and amount"); return; }
            default -> { return; }
        }
        Bukkit.getScheduler().runTask(plugin, () -> open(player));
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) event.setCancelled(true);
    }

    public boolean deposit(Player player, long amount) {
        try {
            if (amount < 1 || amount > Math.floor(economy.balance(player))) return false;
            if (!economy.withdraw(player, amount)) return false;
            if (bank.deposit(player.getUniqueId(), amount)) {
                if (achievements != null) { achievements.increment(player.getUniqueId(), "banking.deposits", 1); achievements.increment(player.getUniqueId(), "banking.deposit_volume", Math.max(1L, amount / 1000L)); }
                return true;
            }
            economy.depositBankWithdrawal(player, amount); // Changed: refund the exact cash amount without treating a rollback as income.
            return false;
        } catch (ReflectiveOperationException error) {
            plugin.getLogger().warning("Bank deposit failed for " + player.getUniqueId() + ": " + error.getMessage());
            return false;
        }
    }

    public boolean withdraw(Player player, long requested) {
        try {
            long cash = (long) Math.floor(economy.balance(player));
            long room = Math.max(0L, cashCap - cash);
            long available = (long) Math.floor(bank.balance(player.getUniqueId()));
            long amount = requested == Long.MAX_VALUE ? Math.min(room, available) : Math.min(requested, Math.min(room, available));
            if (amount < 1 || !bank.withdraw(player.getUniqueId(), amount)) return false;
            if (economy.depositBankWithdrawal(player, amount)) {
                // Changed: completed withdrawals advance bank achievements after Vault confirms the credit.
                if (achievements != null) achievements.increment(player.getUniqueId(), "banking.withdrawals", 1);
                return true;
            } // Changed: bank withdrawal restores previously owned money at its exact amount.
            bank.deposit(player.getUniqueId(), amount); // Changed: restore bank funds if Vault rejects the cash credit.
            return false;
        } catch (ReflectiveOperationException error) {
            plugin.getLogger().warning("Bank withdrawal failed for " + player.getUniqueId() + ": " + error.getMessage());
            return false;
        }
    }

    private void depositAll(Player player) {
        try {
            long amount = (long) Math.floor(economy.balance(player));
            if (amount < 1) message(player, "You have no cash to deposit.");
            else message(player, deposit(player, amount) ? "Deposited " + RupiahFormatter.format(amount) + " into your bank." : "The deposit failed; your cash was preserved.");
        } catch (ReflectiveOperationException error) { message(player, "Could not read your cash balance."); }
    }

    private void withdrawButton(Player player, long amount) {
        message(player, withdraw(player, amount) ? "Withdrawal completed." : "Withdrawal failed. Check your bank balance and available cash capacity.");
    }

    // Changed: use Adventure command suggestions instead of an anvil/sign input that may not translate to Bedrock clients.
    private void suggest(Player player, String command, String description) {
        player.sendMessage(Component.text("Bank action: ", NamedTextColor.GRAY)
                .append(Component.text(command, NamedTextColor.AQUA)
                        .clickEvent(ClickEvent.suggestCommand(command))
                        .hoverEvent(HoverEvent.showText(Component.text(description, NamedTextColor.YELLOW)))));
    }

    private static void fill(Inventory inventory) {
        ItemStack pane = item(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 0; i < inventory.getSize(); i++) inventory.setItem(i, pane);
    }

    private static ItemStack item(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', name));
        meta.setLore(lore.stream().map(line -> ChatColor.translateAlternateColorCodes('&', line)).toList());
        item.setItemMeta(meta);
        return item;
    }

    private void message(Player player, String text) {
        String prefix = plugin.getConfig().getString("messages.action-prefixes.economy", "&f[&fAzzamEconomy&f] &r");
        player.sendMessage(ChatColor.translateAlternateColorCodes('&', prefix + text));
    }

    private static final class Holder implements InventoryHolder {
        private final UUID player;
        private Inventory inventory;
        private Holder(UUID player) { this.player = player; }
        @Override public Inventory getInventory() { return inventory; }
    }
}

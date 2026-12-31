package azzam.core.bank;


import azzam.core.economy.VaultBridge;
import azzam.core.achievement.AchievementService;
import azzam.core.util.RupiahFormatter;
import azzam.core.util.UtcTimestampFormatter;
import azzam.core.util.MiniMessageText;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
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

    // bank transaction achievements are recorded only after the money movement is durable. the GUI waits for both ledgers to agree; I am not throwing confetti over a half-finished transfer.
    public void setAchievementService(AchievementService service) { this.achievements = service; }

    public void open(Player player) {
        // rebuild the bank screen as a balanced five-row layout without changing the account gate. I am moving menu slots, not rewriting who may use the bank.
        if (!bank.hasAccount(player.getUniqueId())) {
            message(player, "Your bank account is not open yet. Use /bank to see the account-creation steps.");
            return;
        }
        try {
            double cash = economy.balance(player);
            double saved = bank.balance(player.getUniqueId());
            Holder holder = new Holder(player.getUniqueId());
            Inventory inventory = Bukkit.createInventory(holder, 45, TITLE);
            holder.inventory = inventory;
            fill(inventory);

            String createdAt = formatCreatedAt(bank.accountCreatedAt(player.getUniqueId()));
            inventory.setItem(4, item(Material.NETHER_STAR, "<gold><bold>AZZAM BANK</bold>", List.of(
                    "<gray>Your personal Rupiah savings account.",
                    "<dark_gray>Deposit and withdrawal controls are arranged symmetrically.")));

            // deposit controls occupy one centered row, with custom/all actions at the outside edges. Fixed slots keep the action row predictable; a bank GUI should not make a deposit feel like an escape-room puzzle.
            inventory.setItem(10, item(Material.PAPER, "<aqua>Custom deposit", List.of(
                    "<gray>Choose a whole Rupiah amount in chat.", "<yellow>Click to enter the amount.")));
            inventory.setItem(12, item(Material.GOLD_NUGGET, "<green>Deposit Rp 1.000", List.of(
                    "<gray>Move Rp 1.000 from cash into savings.")));
            inventory.setItem(13, item(Material.GOLD_INGOT, "<green>Deposit Rp 10.000", List.of(
                    "<gray>Move Rp 10.000 from cash into savings.")));
            inventory.setItem(14, item(Material.GOLD_BLOCK, "<green>Deposit Rp 100.000", List.of(
                    "<gray>Move Rp 100.000 from cash into savings.")));
            inventory.setItem(16, item(Material.HOPPER, "<green>Deposit all cash", List.of(
                    "<gray>Available cash: <white>" + RupiahFormatter.format((long) cash),
                    "<yellow>Move your full spendable balance into savings.")));

            // one centered overview replaces the scattered account/help items from the old GUI. the click handler gets a private snapshot; poking the live inventory collection while Bukkit is iterating it is a great way to make the menu eat itself.
            inventory.setItem(22, item(Material.EMERALD, "<gold><bold>Account overview</bold>", List.of(
                    "<gray>Status: <green>Active",
                    "<gray>Opened: <white>" + (createdAt.isBlank() ? "Existing account" : createdAt),
                    "<gray>Cash: <white>" + RupiahFormatter.format((long) cash),
                    "<gray>Bank: <green>" + RupiahFormatter.format((long) saved),
                    "<gray>Cash capacity: <white>" + RupiahFormatter.format(cashCap),
                    "<gray>Pending overflow: <white>" + RupiahFormatter.format((long) bank.pendingOverflow(player.getUniqueId())),
                    "<gray>Combat debt: <white>" + RupiahFormatter.format((long) bank.debtBalance(player.getUniqueId())))));

            // withdrawal controls mirror the deposit row and use the same four denominations. I kept the historical data shape intact; tidying the representation is not worth breaking somebody’s saved balance.
            inventory.setItem(28, item(Material.PAPER, "<yellow>Custom withdrawal", List.of(
                    "<gray>Choose a whole Rupiah amount in chat.", "<yellow>Click to enter the amount.")));
            inventory.setItem(30, item(Material.GOLD_NUGGET, "<yellow>Withdraw Rp 1.000", List.of(
                    "<gray>Move Rp 1.000 from savings into cash.")));
            inventory.setItem(31, item(Material.GOLD_INGOT, "<yellow>Withdraw Rp 10.000", List.of(
                    "<gray>Move Rp 10.000 from savings into cash.")));
            inventory.setItem(32, item(Material.GOLD_BLOCK, "<yellow>Withdraw Rp 100.000", List.of(
                    "<gray>Move Rp 100.000 from savings into cash.")));
            inventory.setItem(34, item(Material.CHEST, "<yellow>Withdraw maximum", List.of(
                    "<gray>Withdraw as much as your bank and cash capacity allow.")));

            // bank-to-bank transfer is a single centered footer action, separate from cash movement. bank transfers and cash movement stay separate; pretending two ledgers are one is a fine way to grow accounting cruft.
            inventory.setItem(40, item(Material.ENDER_CHEST, "<light_purple><bold>Bank transfer</bold>", List.of(
                    "<gray>Send saved Rupiah to another open bank account.",
                    "<gray>The recipient must be online.",
                    "<yellow>Click to enter the recipient and amount.")));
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
            case 12 -> depositButton(player, 1_000L);
            case 13 -> depositButton(player, 10_000L);
            case 14 -> depositButton(player, 100_000L);
            case 16 -> depositAll(player);
            case 28 -> { suggest(player, "/bank withdraw ", "Enter the amount to withdraw"); return; }
            case 30 -> withdrawButton(player, 1_000L);
            case 31 -> withdrawButton(player, 10_000L);
            case 32 -> withdrawButton(player, 100_000L);
            case 34 -> withdrawButton(player, Long.MAX_VALUE);
            case 40 -> { suggest(player, "/bank transfer ", "Enter an online recipient and amount"); return; }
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
            economy.depositBankWithdrawal(player, amount); // refund the exact cash amount without treating a rollback as income. a refund is an undo operation, not a surprise salary.
            return false;
        } catch (ReflectiveOperationException error) {
            plugin.getLogger().warning("Bank deposit failed for " + player.getUniqueId() + ": " + error.getMessage());
            return false;
        }
    }

    public boolean withdraw(Player player, long requested) {
        try {
            long cash = (long) Math.floor(economy.balance(player));
            // this is the remaining space below the cash cap; larger withdrawals would exceed the account limit. the cap is a hard boundary, not a button suggestion I can politely ignore.
            long cashCapHeadroom = Math.max(0L, cashCap - cash);
            // the saved bank balance is the real withdrawal limit; UI estimates are not evidence. a green button is decoration, not an audit trail; the ledger gets the final word.
            long bankCashActuallyAvailable = (long) Math.floor(bank.balance(player.getUniqueId()));
            // the final amount respects both cap room and saved bank cash; do not let a big button invent a balance. I would rather decline an oversized click than mint a few extra rupiah by accident.
            long safeWithdrawalAmount = requested == Long.MAX_VALUE ? Math.min(cashCapHeadroom, bankCashActuallyAvailable) : Math.min(requested, Math.min(cashCapHeadroom, bankCashActuallyAvailable));
            if (safeWithdrawalAmount < 1 || !bank.withdraw(player.getUniqueId(), safeWithdrawalAmount)) return false;
            if (economy.depositBankWithdrawal(player, safeWithdrawalAmount)) {
                // advance bank achievements only after Vault confirms the credit. I trust the settled balance, not an optimistic callback.
                if (achievements != null) achievements.increment(player.getUniqueId(), "banking.withdrawals", 1);
                return true;
            } // bank withdrawal restores previously owned money at its exact amount. the account gets back what it owned; rounding souvenirs are not part of the deal.
            bank.deposit(player.getUniqueId(), safeWithdrawalAmount); // restore bank funds if Vault rejects the cash credit. the provider gets the final say, not the optimistic GUI animation.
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

    // fixed-value deposit buttons reuse the same cash/bank rollback path as typed deposits. one transaction path is easier to reason about; duplicating money movement is how a tiny typo graduates into a financial incident.
    private void depositButton(Player player, long amount) {
        message(player, deposit(player, amount) ? "Deposited " + RupiahFormatter.format(amount) + " into your bank."
                : "Deposit failed. Check your cash balance and bank account.");
    }

    private void withdrawButton(Player player, long amount) {
        message(player, withdraw(player, amount) ? "Withdrawal completed."
                : "Withdrawal failed. Check your bank balance and available cash capacity.");
    }

    // close the inventory before sending a MiniMessage-backed clickable command suggestion. otherwise the player gets a command link buried underneath an open menu; hardly a grand user experience.
    private void suggest(Player player, String command, String description) {
        player.closeInventory();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) return;
            player.sendMessage(Component.text("Bank action: ", NamedTextColor.GRAY)
                    .append(Component.text(command, NamedTextColor.AQUA)
                            .clickEvent(ClickEvent.suggestCommand(command))
                            .hoverEvent(HoverEvent.showText(Component.text(description, NamedTextColor.YELLOW)))));
        });
    }

    // display legacy ISO instants as a readable UTC date/time without the T or Z markers. the storage format can stay machine-friendly; the player-facing date need not look like a serial number.
    private static String formatCreatedAt(String value) {
        if (value == null || value.isBlank()) return "";
        // share one safe formatter for all stored UTC timestamps displayed to players or staff. A timestamp parser should not improvise when it meets an old record; that is how support tickets learn to multiply.
        return UtcTimestampFormatter.formatOrOriginal(value);
    }

    private static void fill(Inventory inventory) {
        ItemStack pane = item(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 0; i < inventory.getSize(); i++) inventory.setItem(i, pane);
    }

    private static ItemStack item(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        // all colored bank GUI labels and lore now render as Adventure components through MiniMessage. A half-completed transfer is still a failed transaction; the ledger does not award participation trophies.
        meta.displayName(MiniMessageText.parse(name));
        meta.lore(lore.stream().map(MiniMessageText::parse).toList());
        item.setItemMeta(meta);
        return item;
    }

    private void message(Player player, String text) {
        String prefix = plugin.getConfig().getString("messages.action-prefixes.economy", "<white>[<white>AzzamEconomy<white>] <reset>");
        player.sendMessage(MiniMessageText.parse(prefix + text));
    }

    private static final class Holder implements InventoryHolder {
        private final UUID player;
        private Inventory inventory;
        private Holder(UUID player) { this.player = player; }
        @Override public Inventory getInventory() { return inventory; }
    }
}

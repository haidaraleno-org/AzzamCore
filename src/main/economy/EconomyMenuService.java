package azzam.core.economy;


import azzam.core.util.MiniMessageText;
import azzam.core.exchange.DailyRateService;
import azzam.core.exchange.ExchangeService;
import azzam.core.util.RupiahFormatter;
import azzam.core.rank.RankCatalog;
import azzam.core.rank.RankUpgradeService;
import net.kyori.adventure.text.Component;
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

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** EconomyShopGUI-inspired chest menus for Gems balance, rank shop entry, and Rupiah exchange. */
public final class EconomyMenuService implements Listener {
    private static final int MENU_SIZE = 45;
    private static final int OVERVIEW_BALANCE_SLOT = 20;
    private static final int OVERVIEW_RATE_SLOT = 22;
    private static final int OVERVIEW_BUY_SLOT = 24;
    private static final int OVERVIEW_RANK_SLOT = 31;
    // add a separate general store entry without changing the existing exchange or rank-shop slots. the general store gets its own entry; I am not borrowing rank or exchange space and confusing the menu map.
    private static final int OVERVIEW_STORE_SLOT = 33;
    private static final int INFO_SLOT = 41;
    private static final int BACK_SLOT = 36;
    private static final int BALANCE_SLOT = 39;
    private static final int CLOSE_SLOT = 44;
    // the rank shop uses a compact 27-slot layout with dedicated footer actions. twenty-seven slots cover the offer and footer; the old five-row screen was mostly empty air, and I saw no reason to keep the bloat.
    private static final int RANK_SHOP_BACK_SLOT = 18;
    private static final int RANK_SHOP_BALANCE_SLOT = 22;
    private static final int RANK_SHOP_CLOSE_SLOT = 26;
    private static final int RATE_SLOT = 4;
    // all eight quantity controls use fixed 1/4/16/64 steps in both directions. I keep the denominations explicit so one click cannot become a surprise bulk order.
    private static final int MINUS_64_SLOT = 18;
    private static final int MINUS_16_SLOT = 19;
    private static final int MINUS_4_SLOT = 20;
    private static final int MINUS_1_SLOT = 21;
    private static final int QUANTITY_SLOT = 22;
    private static final int PLUS_1_SLOT = 23;
    private static final int PLUS_4_SLOT = 24;
    private static final int PLUS_16_SLOT = 25;
    private static final int PLUS_64_SLOT = 26;
    // keep the confirmation button directly below the center emerald; the separate estimate item is gone. I am preserving the familiar slot rather than making returning players hunt for the button.
    private static final int EXCHANGE_CONFIRM_SLOT = 31;

    private final JavaPlugin plugin;
    private final DailyRateService rates;
    private final ExchangeService exchanges;
    private final PlayerPointsBridge points;
    private RankCatalog rankCatalog;
    private RankUpgradeService rankUpgradeService;
    // keep the product catalogue in its own service; the established rank-purchase path remains untouched. I am not letting an ordinary item listing wander into premium-rank accounting.
    private GemsShopService gemsShopService;
    private static final List<Integer> RANK_OFFER_SLOTS = List.of(10, 11, 12, 14, 15, 16);
    private static final List<Material> RANK_MATERIALS = List.of(Material.IRON_INGOT, Material.GOLD_INGOT, Material.DIAMOND, Material.EMERALD, Material.DIAMOND_BLOCK, Material.NETHER_STAR);

    public EconomyMenuService(JavaPlugin plugin, DailyRateService rates, ExchangeService exchanges, PlayerPointsBridge points) {
        this.plugin = plugin; this.rates = rates; this.exchanges = exchanges; this.points = points;
    }

    public int balance(Player player) throws ReflectiveOperationException { return points.balance(player.getUniqueId()); }

    // attach the rank catalogue and Gems purchase service after providers initialize. An early button wired to nothing is a wonderfully useless ornament; I wait until the API is awake.
    public void configureRankShop(RankCatalog catalog, RankUpgradeService upgrades) {
        this.rankCatalog = catalog;
        this.rankUpgradeService = upgrades;
    }

    // attach the additive store only after its voucher dependency is ready. i would rather reject an awkward amount than silently mint or erase currency.
    public void configureGemsShop(GemsShopService shop) { this.gemsShopService = shop; }

    public void openOverview(Player player) {
        try { rates.rollIfUtcDayChanged(); }
        catch (IOException error) { plugin.getLogger().severe("Could not refresh rate while opening Gems overview: " + error.getMessage()); sendPlayer(player, "The current exchange rate could not be verified. Please try again shortly."); return; }
        Inventory inventory = createMenu(MenuType.OVERVIEW, 1, "<dark_gray>Gems");
        fillFrame(inventory);
        int currentBalance = readBalance(player);
        setItem(inventory, OVERVIEW_BALANCE_SLOT, Material.EMERALD, "<green>Your Gems", List.of(
                "<gray>Personal balance: <aqua>" + (currentBalance < 0 ? "Unavailable" : currentBalance + " Gems"),
                "<dark_gray>Gems are account-bound and cannot be transferred.", "<dark_gray>Your Rupiah wallet remains separate."));
        setItem(inventory, OVERVIEW_RATE_SLOT, Material.GOLD_INGOT, "<gold>Today's Exchange Rate", List.of(
                "<yellow>1 Gem <gray>= <white>" + RupiahFormatter.format(rates.currentRate()),
                "<dark_gray>Resets on the UTC calendar day.", "<dark_gray>The same quote is used at confirmation."));
        setItem(inventory, OVERVIEW_BUY_SLOT, Material.EMERALD_BLOCK, "<green>Buy Gems", List.of(
                "<gray>Open the quantity-based exchange menu.", "<dark_gray>Choose 1, 4, 16, or 64 Gems per click.", "<dark_gray>Bulk exchange is available up to 1,000,000 Gems."));
        // the rank shop is now a live Gems purchase flow, not a placeholder entry. I would rather show a real transaction route than leave a pretty button with no job.
        setItem(inventory, OVERVIEW_RANK_SLOT, Material.NETHER_STAR, "<light_purple>Rank Shop", List.of(
                "<gray>Purchase permanent premium rank upgrades with Gems.", "<gray>VIP through MYTHIC offers are listed by tier.", "<dark_gray>Also available through /rankshop."));
        // expose non-rank shop categories through a separate button, leaving the rank shop unchanged. I keep the two price systems apart; mixing them would be a wonderfully stupid mess.
        setItem(inventory, OVERVIEW_STORE_SLOT, Material.CHEST, "<green>Gems Store", List.of(
                "<gray>Browse crate keys, cosmetics, convenience perks,", "<gray>special items and custom vouchers.", "<dark_gray>Also available through /gems shop."));
        setItem(inventory, INFO_SLOT, Material.BOOK, "<aqua>How Gems Work", List.of(
                "<gray>Gems are separate from Rupiah.", "<gray>Player-to-player transfers are disabled.",
                "<gray>Every exchange is journaled for recovery.", "<gray>Large exchanges may receive a short cooldown."));
        setItem(inventory, CLOSE_SLOT, Material.BARRIER, "<red>Close", List.of("<gray>Close this menu."));
        player.openInventory(inventory);
    }

    public void openRankShop(Player player) {
        Inventory inventory;
        // the Rank Shop now displays only upward upgrades available to this player's current LuckPerms rank. I refuse to offer a downgrade and then make the player explain why the menu suggested it.
        List<RankCatalog.RankDefinition> available = rankCatalog == null || rankUpgradeService == null
                ? List.of() : rankUpgradeService.availableOffers(player);
        List<String> offers = available.stream().map(RankCatalog.RankDefinition::id).toList();
        // use a 3-row GUI instead of the previous oversized 5-row layout. the old screen had more empty space than useful decisions; I am not charging players rent for inventory slots.
        inventory = createMenuSized(MenuType.RANK_SHOP, 27, 0, null, offers, "<dark_purple>Ranks • Gems");
        fillFrame(inventory);
        setItem(inventory, 4, Material.NETHER_STAR, "<light_purple>Premium Rank Shop", List.of(
                "<gray>Permanent rank upgrades purchased with Gems.",
                "<dark_gray>Only higher ranks are displayed; purchases cannot downgrade you.",
                "<dark_gray>A successful purchase updates your LuckPerms rank."));
        if (rankUpgradeService == null || rankCatalog == null) {
            setItem(inventory, 13, Material.BARRIER, "<red>Rank shop unavailable", List.of("<gray>LuckPerms or the rank catalog is unavailable."));
        } else if (offers.isEmpty()) {
            setItem(inventory, 13, Material.BARRIER, "<red>No eligible upgrades", List.of(
                    "<gray>Your current rank has no higher purchasable tier.", "<dark_gray>Staff and special ranks cannot be purchased through this shop."));
        } else {
            for (int index = 0; index < offers.size() && index < RANK_OFFER_SLOTS.size(); index++) {
                RankCatalog.RankDefinition rank = available.get(index);
                List<String> lore = new ArrayList<>();
                lore.add("<gray>Price: <aqua>" + rank.priceGems() + " Gems");
                lore.add("<gray>Homes: <white>" + (rank.homeLimit() < 0 ? "Unlimited" : rank.homeLimit()));
                // show every configured benefit on the rank offer so players can compare upgrades without guessing. no speculative credit here; the external provider must confirm the movement first.
                // render the benefits heading and individual entries with MiniMessage gradients/colors.
                lore.add("<dark_gray>✦</dark_gray> <gradient:#a78bfa:#67e8f9><bold>BENEFITS</bold></gradient>");
                for (String benefit : rank.benefits()) lore.add("<aqua>◆</aqua> <white>" + benefit + "</white>");
                lore.add("<yellow>Click to review this upgrade.");
                setItem(inventory, RANK_OFFER_SLOTS.get(index), RANK_MATERIALS.get(index), "<light_purple>" + rank.displayName(), lore);
            }
        }
        int currentBalance = readBalance(player);
        setItem(inventory, RANK_SHOP_BALANCE_SLOT, Material.EMERALD, "<aqua>Your Gems", List.of("<gray>Balance: <white>" + (currentBalance < 0 ? "Unavailable" : currentBalance + " Gems")));
        setItem(inventory, RANK_SHOP_BACK_SLOT, Material.ARROW, "<yellow>Back", List.of("<gray>Return to the Gems overview."));
        setItem(inventory, RANK_SHOP_CLOSE_SLOT, Material.BARRIER, "<red>Close", List.of("<gray>Close this menu."));
        player.openInventory(inventory);
    }

    private void openRankConfirmation(Player player, String rankId) {
        RankCatalog.RankDefinition rank = rankCatalog == null ? null : rankCatalog.get(rankId);
        if (rank == null || !rank.purchaseEnabled() || rankUpgradeService == null) { openRankShop(player); return; }
        Inventory inventory = createMenu(MenuType.RANK_CONFIRM, 0, rankId, List.of(), "<dark_purple>Confirm • " + rank.displayName());
        fillFrame(inventory);
        // confirmation repeats the full rank benefit list before the irreversible purchase button. players should see the actual deal before spending Gems; hiding the details behind another click would be a cringe purchase flow.
        List<String> confirmationLore = new ArrayList<>(List.of(
                "<gray>Permanent rank upgrade", "<gray>Price: <aqua>" + rank.priceGems() + " Gems",
                "<gray>Your balance: <white>" + readBalance(player) + " Gems",
                "<gray>Homes: <white>" + (rank.homeLimit() < 0 ? "Unlimited" : rank.homeLimit()),
                "<dark_gray>Your current rank is replaced by this premium tier.", "<dark_gray>Benefits:"));
        // the confirmation screen uses the same MiniMessage benefit styling as the compact rank offer list.
        for (String benefit : rank.benefits()) confirmationLore.add("<aqua>◆</aqua> <white>" + benefit + "</white>");
        setItem(inventory, 22, Material.NETHER_STAR, "<light_purple>" + rank.displayName(), confirmationLore);
        setItem(inventory, 31, Material.EMERALD_BLOCK, "<green>Confirm Purchase", List.of(
                "<gray>Spend <aqua>" + rank.priceGems() + " Gems", "<gray>Receive permanent rank: <light_purple>" + rank.displayName(),
                "<red>This action cannot be automatically reversed."));
        setItem(inventory, BACK_SLOT, Material.ARROW, "<yellow>Back to Ranks", List.of("<gray>Choose another rank."));
        setItem(inventory, CLOSE_SLOT, Material.BARRIER, "<red>Cancel", List.of("<gray>Close this menu."));
        player.openInventory(inventory);
    }

    public void openExchange(Player player) { openExchange(player, 1); }

    public void openExchange(Player player, int requestedAmount) {
        try { rates.rollIfUtcDayChanged(); }
        catch (IOException error) { plugin.getLogger().severe("Could not refresh rate while opening Gems GUI: " + error.getMessage()); sendPlayer(player, "The current exchange rate could not be verified. Please try again shortly."); return; }
        int maximumGems = maximumGems();
        int amount = Math.max(1, Math.min(maximumGems, requestedAmount));
        Inventory inventory = createMenu(MenuType.EXCHANGE, amount, "<dark_gray>Buy Gems • " + amount);
        fillFrame(inventory);
        long totalPrice;
        try { totalPrice = Math.multiplyExact(rates.currentRate(), (long) amount); }
        catch (ArithmeticException overflow) { totalPrice = -1; }
        long cooldownSeconds = totalPrice < 0 ? 0 : exchanges.previewCooldownSeconds(amount, rates.currentRate());
        long remainingCooldown = exchanges.cooldownRemainingMillis(player.getUniqueId());
        setItem(inventory, RATE_SLOT, Material.GOLD_INGOT, "<gold>Today's Exchange Rate", List.of(
                "<yellow>1 Gem <gray>= <white>" + RupiahFormatter.format(rates.currentRate()),
                "<dark_gray>UTC daily rate; quote is refreshed automatically.", "<dark_gray>Maximum per exchange: <white>" + maximumGems + " Gems"));
        setItem(inventory, MINUS_64_SLOT, Material.REDSTONE_BLOCK, "<red>−64", List.of("<gray>Decrease by exactly 64 Gems."));
        setItem(inventory, MINUS_16_SLOT, Material.REDSTONE, "<red>−16", List.of("<gray>Decrease by exactly 16 Gems."));
        setItem(inventory, MINUS_4_SLOT, Material.RED_DYE, "<red>−4", List.of("<gray>Decrease by exactly 4 Gems."));
        setItem(inventory, MINUS_1_SLOT, Material.PAPER, "<red>−1", List.of("<gray>Decrease by exactly 1 Gem."));
        setItem(inventory, QUANTITY_SLOT, Material.EMERALD, "<green>Selected: " + amount + " Gems", List.of(
                "<gray>Purchase quantity: <aqua>" + amount, "<gray>Unit rate: <white>" + RupiahFormatter.format(rates.currentRate()),
                "<dark_gray>Maximum: " + maximumGems + " Gems.", "<dark_gray>Gems cannot be transferred."), amount);
        setItem(inventory, PLUS_1_SLOT, Material.PAPER, "<green>+1", List.of("<gray>Increase by exactly 1 Gem."));
        setItem(inventory, PLUS_4_SLOT, Material.LIME_DYE, "<green>+4", List.of("<gray>Increase by exactly 4 Gems."));
        setItem(inventory, PLUS_16_SLOT, Material.EMERALD, "<green>+16", List.of("<gray>Increase by exactly 16 Gems."));
        setItem(inventory, PLUS_64_SLOT, Material.EMERALD_BLOCK, "<green>+64", List.of("<gray>Increase by exactly 64 Gems."));
        setItem(inventory, BACK_SLOT, Material.ARROW, "<yellow>Back", List.of("<gray>Return to the Gems overview."));
        int currentBalance = readBalance(player);
        setItem(inventory, BALANCE_SLOT, Material.PAPER, "<aqua>Your Balance", List.of(
                "<gray>" + (currentBalance < 0 ? "Unavailable" : currentBalance + " Gems"), "<dark_gray>Gems cannot be transferred."));
        boolean cooldownActive = remainingCooldown > 0;
        boolean canQuote = totalPrice >= 0;
        List<String> confirmLore = new ArrayList<>();
        confirmLore.add("<gray>Receive: <aqua>" + amount + " Gems");
        confirmLore.add("<gray>Estimated total: <yellow>" + (canQuote ? RupiahFormatter.format(totalPrice) : "Unavailable"));
        confirmLore.add("<gray>Unit price: <white>" + RupiahFormatter.format(rates.currentRate()));
        confirmLore.add(cooldownSeconds == 0 ? "<gray>Cooldown after purchase: <green>None" : "<gray>Cooldown after purchase: <yellow>" + ExchangeService.formatCooldown(cooldownSeconds * 1000L));
        if (cooldownActive) confirmLore.add("<red>You can exchange again in " + ExchangeService.formatCooldown(remainingCooldown));
        confirmLore.add("<dark_gray>Click to confirm a journaled exchange.");
        setItem(inventory, EXCHANGE_CONFIRM_SLOT, (!canQuote || cooldownActive) ? Material.BARRIER : Material.EMERALD_BLOCK,
                cooldownActive ? "<red>Exchange Cooldown" : canQuote ? "<green>Confirm Purchase" : "<red>Price unavailable", confirmLore);
        setItem(inventory, INFO_SLOT, Material.BOOK, "<aqua>Purchase Information", List.of(
                "<gray>Use the dedicated −/+ buttons for 1, 4, 16, or 64.",
                "<gray>The maximum bulk exchange is " + maximumGems + " Gems.",
                "<gray>Below 1,000 Gems: no cooldown.", "<gray>At 1,000+ Gems: cooldown scales with the Rupiah value.",
                "<dark_gray>The cooldown remains after reconnecting."));
        setItem(inventory, CLOSE_SLOT, Material.BARRIER, "<red>Close", List.of("<gray>Close this menu."));
        player.openInventory(inventory);
    }

    @EventHandler
    public void onMenuClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof MenuHolder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;
        int rawSlot = event.getRawSlot();
        if (rawSlot < 0 || rawSlot >= event.getView().getTopInventory().getSize()) return;
        if (holder.type == MenuType.OVERVIEW) {
            if (rawSlot == OVERVIEW_BUY_SLOT) openExchange(player);
            else if (rawSlot == OVERVIEW_RANK_SLOT) openRankShop(player);
            else if (rawSlot == OVERVIEW_STORE_SLOT && gemsShopService != null) gemsShopService.openCategories(player);
            else if (rawSlot == CLOSE_SLOT) player.closeInventory();
            return;
        }
        if (holder.type == MenuType.RANK_SHOP) {
            if (rawSlot == RANK_SHOP_CLOSE_SLOT) { player.closeInventory(); return; }
            if (rawSlot == RANK_SHOP_BACK_SLOT) { openOverview(player); return; }
            int offerIndex = RANK_OFFER_SLOTS.indexOf(rawSlot);
            if (offerIndex >= 0 && offerIndex < holder.rankOffers.size()) openRankConfirmation(player, holder.rankOffers.get(offerIndex));
            return;
        }
        if (rawSlot == CLOSE_SLOT) { player.closeInventory(); return; }
        if (holder.type == MenuType.RANK_CONFIRM) {
            if (rawSlot == BACK_SLOT) { openRankShop(player); return; }
            if (rawSlot == 31 && holder.rankId != null && rankUpgradeService != null) {
                String rankId = holder.rankId;
                rankUpgradeService.purchase(player, rankId, points).whenComplete((result, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
                    if (error != null) sendPlayer(player, "The rank purchase could not be completed. Contact staff before retrying.");
                    else sendPlayer(player, result.message());
                    openRankShop(player);
                }));
            }
            return;
        }
        if (rawSlot == BACK_SLOT) { openOverview(player); return; }
        int delta = switch (rawSlot) {
            case MINUS_1_SLOT -> -1; case MINUS_4_SLOT -> -4; case MINUS_16_SLOT -> -16; case MINUS_64_SLOT -> -64;
            case PLUS_1_SLOT -> 1; case PLUS_4_SLOT -> 4; case PLUS_16_SLOT -> 16; case PLUS_64_SLOT -> 64;
            default -> 0;
        };
        if (delta != 0) { openExchange(player, GemsQuantity.adjust(holder.amount, delta, maximumGems())); return; }
        if (rawSlot == EXCHANGE_CONFIRM_SLOT) {
            if (holder.amount < 1 || holder.amount > maximumGems()) return;
            // gUI purchases use the same transaction/cooldown service as /exchangegems <amount>. separate GUI math would be a fast lane to mismatched balances and player-facing bullshit.
            ExchangeService.Result result = exchanges.exchange(player, holder.amount);
            sendPlayer(player, result.message());
            if (result.transactionId() != null) sendPlayer(player, "Transaction: " + result.transactionId());
            openExchange(player, holder.amount);
        }
    }

    @EventHandler
    public void onMenuDrag(InventoryDragEvent event) { if (event.getView().getTopInventory().getHolder() instanceof MenuHolder) event.setCancelled(true); }

    private int maximumGems() { return Math.max(1, plugin.getConfig().getInt("exchange.maximum-gems-per-transaction", 1_000_000)); }
    private Inventory createMenu(MenuType type, int amount, String title) { return createMenu(type, amount, null, List.of(), title); }
    private Inventory createMenu(MenuType type, int amount, String rankId, List<String> offers, String title) { return createMenuSized(type, MENU_SIZE, amount, rankId, offers, title); }
    // sized inventory creation lets the Rank Shop stay compact without altering exchange/confirmation layouts.
    private Inventory createMenuSized(MenuType type, int size, int amount, String rankId, List<String> offers, String title) { MenuHolder holder = new MenuHolder(type, amount, rankId, offers); Inventory inventory = Bukkit.createInventory(holder, size, MiniMessageText.parse(title)); holder.inventory = inventory; return inventory; }
    private void fillFrame(Inventory inventory) { ItemStack filler = new ItemStack(Material.BLACK_STAINED_GLASS_PANE); ItemMeta meta = filler.getItemMeta(); meta.setDisplayName(" "); filler.setItemMeta(meta); for (int slot = 0; slot < inventory.getSize(); slot++) inventory.setItem(slot, filler); }
    private void setItem(Inventory inventory, int slot, Material material, String name, List<String> lore) { setItem(inventory, slot, material, name, lore, 1); }
    private void setItem(Inventory inventory, int slot, Material material, String name, List<String> lore, int amount) {
        ItemStack item = new ItemStack(material, Math.max(1, Math.min(64, amount)));
        ItemMeta meta = item.getItemMeta();
        // gUI labels/lore accept MiniMessage; existing legacy &-colored strings are safely retained as fallback. currency paths are where clever shortcuts go to become support tickets.
        // render every economy/rank menu label as a MiniMessage component, including legacy config colors.
        meta.displayName(MiniMessageText.parse(name));
        meta.lore(lore.stream().map(MiniMessageText::parse).toList());
        item.setItemMeta(meta);
        inventory.setItem(slot, item);
    }

    private int readBalance(Player player) { try { return points.balance(player.getUniqueId()); } catch (ReflectiveOperationException | RuntimeException error) { plugin.getLogger().warning("Could not read Gems balance for " + player.getUniqueId() + ": " + error.getMessage()); return -1; } }
    private void sendPlayer(Player player, String message) {
        // gems GUI errors and transaction responses use the dedicated economy identity instead of the generic SERVER prefix.
        String prefix = plugin.getConfig().getString("messages.action-prefixes.economy", "<white>[<white>AzzamEconomy<white>] <reset>");
        MiniMessageText.send(player, prefix + message);
    }
    private enum MenuType { OVERVIEW, EXCHANGE, RANK_SHOP, RANK_CONFIRM }
    private static final class MenuHolder implements InventoryHolder {
        private final MenuType type; private final int amount; private final String rankId; private final List<String> rankOffers; private Inventory inventory;
        private MenuHolder(MenuType type, int amount, String rankId, List<String> rankOffers) { this.type = type; this.amount = amount; this.rankId = rankId; this.rankOffers = List.copyOf(rankOffers); }
        @Override public Inventory getInventory() { return inventory; }
    }
}

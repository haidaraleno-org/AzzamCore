package id.azzam.server.core.economy;

import id.azzam.server.core.exchange.DailyRateService;
import id.azzam.server.core.exchange.ExchangeService;
import id.azzam.server.core.util.RupiahFormatter;
import id.azzam.server.core.rank.RankCatalog;
import id.azzam.server.core.rank.RankUpgradeService;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.Component;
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
    // Build 13: add a separate general store entry without changing the existing exchange or rank-shop slots.
    private static final int OVERVIEW_STORE_SLOT = 33;
    private static final int INFO_SLOT = 41;
    private static final int BACK_SLOT = 36;
    private static final int BALANCE_SLOT = 39;
    private static final int CLOSE_SLOT = 44;
    // Changed: the rank shop uses a compact 27-slot layout with dedicated footer actions.
    private static final int RANK_SHOP_BACK_SLOT = 18;
    private static final int RANK_SHOP_BALANCE_SLOT = 22;
    private static final int RANK_SHOP_CLOSE_SLOT = 26;
    private static final int RATE_SLOT = 4;
    // Changed: all eight quantity controls now have explicit fixed 1/4/16/64 values in both directions.
    private static final int MINUS_64_SLOT = 18;
    private static final int MINUS_16_SLOT = 19;
    private static final int MINUS_4_SLOT = 20;
    private static final int MINUS_1_SLOT = 21;
    private static final int QUANTITY_SLOT = 22;
    private static final int PLUS_1_SLOT = 23;
    private static final int PLUS_4_SLOT = 24;
    private static final int PLUS_16_SLOT = 25;
    private static final int PLUS_64_SLOT = 26;
    // Changed: the confirmation button occupies the slot directly below the center emerald; no separate estimate item remains.
    private static final int EXCHANGE_CONFIRM_SLOT = 31;

    private final JavaPlugin plugin;
    private final DailyRateService rates;
    private final ExchangeService exchanges;
    private final PlayerPointsBridge points;
    private RankCatalog rankCatalog;
    private RankUpgradeService rankUpgradeService;
    // Build 13: the new product catalogue is a separate service so the existing rank-shop logic stays intact.
    private GemsShopService gemsShopService;
    private static final List<Integer> RANK_OFFER_SLOTS = List.of(10, 11, 12, 14, 15, 16);
    private static final List<Material> RANK_MATERIALS = List.of(Material.IRON_INGOT, Material.GOLD_INGOT, Material.DIAMOND, Material.EMERALD, Material.DIAMOND_BLOCK, Material.NETHER_STAR);

    public EconomyMenuService(JavaPlugin plugin, DailyRateService rates, ExchangeService exchanges, PlayerPointsBridge points) {
        this.plugin = plugin; this.rates = rates; this.exchanges = exchanges; this.points = points;
    }

    public int balance(Player player) throws ReflectiveOperationException { return points.balance(player.getUniqueId()); }

    // Changed: attach the canonical LuckPerms rank catalog and Gems purchase service after provider initialization.
    public void configureRankShop(RankCatalog catalog, RankUpgradeService upgrades) {
        this.rankCatalog = catalog;
        this.rankUpgradeService = upgrades;
    }

    // Build 13: attach the additive store only after its voucher dependency is ready.
    public void configureGemsShop(GemsShopService shop) { this.gemsShopService = shop; }

    public void openOverview(Player player) {
        try { rates.rollIfUtcDayChanged(); }
        catch (IOException error) { plugin.getLogger().severe("Could not refresh rate while opening Gems overview: " + error.getMessage()); sendPlayer(player, "The current exchange rate could not be verified. Please try again shortly."); return; }
        Inventory inventory = createMenu(MenuType.OVERVIEW, 1, ChatColor.DARK_GRAY + "Gems");
        fillFrame(inventory);
        int currentBalance = readBalance(player);
        setItem(inventory, OVERVIEW_BALANCE_SLOT, Material.EMERALD, "&aYour Gems", List.of(
                "&7Personal balance: &b" + (currentBalance < 0 ? "Unavailable" : currentBalance + " Gems"),
                "&8Gems are account-bound and cannot be transferred.", "&8Your Rupiah wallet remains separate."));
        setItem(inventory, OVERVIEW_RATE_SLOT, Material.GOLD_INGOT, "&6Today's Exchange Rate", List.of(
                "&e1 Gem &7= &f" + RupiahFormatter.format(rates.currentRate()),
                "&8Resets on the UTC calendar day.", "&8The same quote is used at confirmation."));
        setItem(inventory, OVERVIEW_BUY_SLOT, Material.EMERALD_BLOCK, "&aBuy Gems", List.of(
                "&7Open the quantity-based exchange menu.", "&8Choose 1, 4, 16, or 64 Gems per click.", "&8Bulk exchange is available up to 1,000,000 Gems."));
        // Changed: the rank shop is now a live Gems purchase flow, not a placeholder entry.
        setItem(inventory, OVERVIEW_RANK_SLOT, Material.NETHER_STAR, "&dRank Shop", List.of(
                "&7Purchase permanent premium rank upgrades with Gems.", "&7VIP through MYTHIC offers are listed by tier.", "&8Also available through /rankshop."));
        // Build 13: expose the new non-rank shop categories as a separate button; rank prices and GUI remain unchanged.
        setItem(inventory, OVERVIEW_STORE_SLOT, Material.CHEST, "&aGems Store", List.of(
                "&7Browse crate keys, cosmetics, convenience perks,", "&7special items and custom vouchers.", "&8Also available through /gems shop."));
        setItem(inventory, INFO_SLOT, Material.BOOK, "&bHow Gems Work", List.of(
                "&7Gems are separate from Rupiah.", "&7Player-to-player transfers are disabled.",
                "&7Every exchange is journaled for recovery.", "&7Large exchanges may receive a short cooldown."));
        setItem(inventory, CLOSE_SLOT, Material.BARRIER, "&cClose", List.of("&7Close this menu."));
        player.openInventory(inventory);
    }

    public void openRankShop(Player player) {
        Inventory inventory;
        // Changed: the Rank Shop now displays only upward upgrades available to this player's current LuckPerms rank.
        List<RankCatalog.RankDefinition> available = rankCatalog == null || rankUpgradeService == null
                ? List.of() : rankUpgradeService.availableOffers(player);
        List<String> offers = available.stream().map(RankCatalog.RankDefinition::id).toList();
        // Changed: use a 3-row GUI instead of the previous oversized 5-row layout.
        inventory = createMenuSized(MenuType.RANK_SHOP, 27, 0, null, offers, ChatColor.DARK_PURPLE + "Ranks • Gems");
        fillFrame(inventory);
        setItem(inventory, 4, Material.NETHER_STAR, "&dPremium Rank Shop", List.of(
                "&7Permanent rank upgrades purchased with Gems.",
                "&8Only higher ranks are displayed; purchases cannot downgrade you.",
                "&8A successful purchase updates your LuckPerms rank."));
        if (rankUpgradeService == null || rankCatalog == null) {
            setItem(inventory, 13, Material.BARRIER, "&cRank shop unavailable", List.of("&7LuckPerms or the rank catalog is unavailable."));
        } else if (offers.isEmpty()) {
            setItem(inventory, 13, Material.BARRIER, "&cNo eligible upgrades", List.of(
                    "&7Your current rank has no higher purchasable tier.", "&8Staff and special ranks cannot be purchased through this shop."));
        } else {
            for (int index = 0; index < offers.size() && index < RANK_OFFER_SLOTS.size(); index++) {
                RankCatalog.RankDefinition rank = available.get(index);
                List<String> lore = new ArrayList<>();
                lore.add("&7Price: &b" + rank.priceGems() + " Gems");
                lore.add("&7Homes: &f" + (rank.homeLimit() < 0 ? "Unlimited" : rank.homeLimit()));
                // Changed: show every configured benefit on the rank offer so players can compare upgrades without guessing.
                // Changed: render the benefits heading and individual entries with MiniMessage gradients/colors.
                lore.add("<dark_gray>✦</dark_gray> <gradient:#a78bfa:#67e8f9><bold>BENEFITS</bold></gradient>");
                for (String benefit : rank.benefits()) lore.add("<aqua>◆</aqua> <white>" + benefit + "</white>");
                lore.add("&eClick to review this upgrade.");
                setItem(inventory, RANK_OFFER_SLOTS.get(index), RANK_MATERIALS.get(index), "&d" + rank.displayName(), lore);
            }
        }
        int currentBalance = readBalance(player);
        setItem(inventory, RANK_SHOP_BALANCE_SLOT, Material.EMERALD, "&bYour Gems", List.of("&7Balance: &f" + (currentBalance < 0 ? "Unavailable" : currentBalance + " Gems")));
        setItem(inventory, RANK_SHOP_BACK_SLOT, Material.ARROW, "&eBack", List.of("&7Return to the Gems overview."));
        setItem(inventory, RANK_SHOP_CLOSE_SLOT, Material.BARRIER, "&cClose", List.of("&7Close this menu."));
        player.openInventory(inventory);
    }

    private void openRankConfirmation(Player player, String rankId) {
        RankCatalog.RankDefinition rank = rankCatalog == null ? null : rankCatalog.get(rankId);
        if (rank == null || !rank.purchaseEnabled() || rankUpgradeService == null) { openRankShop(player); return; }
        Inventory inventory = createMenu(MenuType.RANK_CONFIRM, 0, rankId, List.of(), ChatColor.DARK_PURPLE + "Confirm • " + rank.displayName());
        fillFrame(inventory);
        // Changed: confirmation repeats the full rank benefit list before the irreversible purchase button.
        List<String> confirmationLore = new ArrayList<>(List.of(
                "&7Permanent rank upgrade", "&7Price: &b" + rank.priceGems() + " Gems",
                "&7Your balance: &f" + readBalance(player) + " Gems",
                "&7Homes: &f" + (rank.homeLimit() < 0 ? "Unlimited" : rank.homeLimit()),
                "&8Your current rank is replaced by this premium tier.", "&8Benefits:"));
        // Changed: the confirmation screen uses the same MiniMessage benefit styling as the compact rank offer list.
        for (String benefit : rank.benefits()) confirmationLore.add("<aqua>◆</aqua> <white>" + benefit + "</white>");
        setItem(inventory, 22, Material.NETHER_STAR, "&d" + rank.displayName(), confirmationLore);
        setItem(inventory, 31, Material.EMERALD_BLOCK, "&aConfirm Purchase", List.of(
                "&7Spend &b" + rank.priceGems() + " Gems", "&7Receive permanent rank: &d" + rank.displayName(),
                "&cThis action cannot be automatically reversed."));
        setItem(inventory, BACK_SLOT, Material.ARROW, "&eBack to Ranks", List.of("&7Choose another rank."));
        setItem(inventory, CLOSE_SLOT, Material.BARRIER, "&cCancel", List.of("&7Close this menu."));
        player.openInventory(inventory);
    }

    public void openExchange(Player player) { openExchange(player, 1); }

    public void openExchange(Player player, int requestedAmount) {
        try { rates.rollIfUtcDayChanged(); }
        catch (IOException error) { plugin.getLogger().severe("Could not refresh rate while opening Gems GUI: " + error.getMessage()); sendPlayer(player, "The current exchange rate could not be verified. Please try again shortly."); return; }
        int maximumGems = maximumGems();
        int amount = Math.max(1, Math.min(maximumGems, requestedAmount));
        Inventory inventory = createMenu(MenuType.EXCHANGE, amount, ChatColor.DARK_GRAY + "Buy Gems • " + amount);
        fillFrame(inventory);
        long totalPrice;
        try { totalPrice = Math.multiplyExact(rates.currentRate(), (long) amount); }
        catch (ArithmeticException overflow) { totalPrice = -1; }
        long cooldownSeconds = totalPrice < 0 ? 0 : exchanges.previewCooldownSeconds(amount, rates.currentRate());
        long remainingCooldown = exchanges.cooldownRemainingMillis(player.getUniqueId());
        setItem(inventory, RATE_SLOT, Material.GOLD_INGOT, "&6Today's Exchange Rate", List.of(
                "&e1 Gem &7= &f" + RupiahFormatter.format(rates.currentRate()),
                "&8UTC daily rate; quote is refreshed automatically.", "&8Maximum per exchange: &f" + maximumGems + " Gems"));
        setItem(inventory, MINUS_64_SLOT, Material.REDSTONE_BLOCK, "&c−64", List.of("&7Decrease by exactly 64 Gems."));
        setItem(inventory, MINUS_16_SLOT, Material.REDSTONE, "&c−16", List.of("&7Decrease by exactly 16 Gems."));
        setItem(inventory, MINUS_4_SLOT, Material.RED_DYE, "&c−4", List.of("&7Decrease by exactly 4 Gems."));
        setItem(inventory, MINUS_1_SLOT, Material.PAPER, "&c−1", List.of("&7Decrease by exactly 1 Gem."));
        setItem(inventory, QUANTITY_SLOT, Material.EMERALD, "&aSelected: " + amount + " Gems", List.of(
                "&7Purchase quantity: &b" + amount, "&7Unit rate: &f" + RupiahFormatter.format(rates.currentRate()),
                "&8Maximum: " + maximumGems + " Gems.", "&8Gems cannot be transferred."), amount);
        setItem(inventory, PLUS_1_SLOT, Material.PAPER, "&a+1", List.of("&7Increase by exactly 1 Gem."));
        setItem(inventory, PLUS_4_SLOT, Material.LIME_DYE, "&a+4", List.of("&7Increase by exactly 4 Gems."));
        setItem(inventory, PLUS_16_SLOT, Material.EMERALD, "&a+16", List.of("&7Increase by exactly 16 Gems."));
        setItem(inventory, PLUS_64_SLOT, Material.EMERALD_BLOCK, "&a+64", List.of("&7Increase by exactly 64 Gems."));
        setItem(inventory, BACK_SLOT, Material.ARROW, "&eBack", List.of("&7Return to the Gems overview."));
        int currentBalance = readBalance(player);
        setItem(inventory, BALANCE_SLOT, Material.PAPER, "&bYour Balance", List.of(
                "&7" + (currentBalance < 0 ? "Unavailable" : currentBalance + " Gems"), "&8Gems cannot be transferred."));
        boolean cooldownActive = remainingCooldown > 0;
        boolean canQuote = totalPrice >= 0;
        List<String> confirmLore = new ArrayList<>();
        confirmLore.add("&7Receive: &b" + amount + " Gems");
        confirmLore.add("&7Estimated total: &e" + (canQuote ? RupiahFormatter.format(totalPrice) : "Unavailable"));
        confirmLore.add("&7Unit price: &f" + RupiahFormatter.format(rates.currentRate()));
        confirmLore.add(cooldownSeconds == 0 ? "&7Cooldown after purchase: &aNone" : "&7Cooldown after purchase: &e" + ExchangeService.formatCooldown(cooldownSeconds * 1000L));
        if (cooldownActive) confirmLore.add("&cYou can exchange again in " + ExchangeService.formatCooldown(remainingCooldown));
        confirmLore.add("&8Click to confirm a journaled exchange.");
        setItem(inventory, EXCHANGE_CONFIRM_SLOT, (!canQuote || cooldownActive) ? Material.BARRIER : Material.EMERALD_BLOCK,
                cooldownActive ? "&cExchange Cooldown" : canQuote ? "&aConfirm Purchase" : "&cPrice unavailable", confirmLore);
        setItem(inventory, INFO_SLOT, Material.BOOK, "&bPurchase Information", List.of(
                "&7Use the dedicated −/+ buttons for 1, 4, 16, or 64.",
                "&7The maximum bulk exchange is " + maximumGems + " Gems.",
                "&7Below 1,000 Gems: no cooldown.", "&7At 1,000+ Gems: cooldown scales with the Rupiah value.",
                "&8The cooldown remains after reconnecting."));
        setItem(inventory, CLOSE_SLOT, Material.BARRIER, "&cClose", List.of("&7Close this menu."));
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
            // Changed: GUI purchases use the same transaction/cooldown service as /exchangegems <amount>.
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
    // Changed: sized inventory creation lets the Rank Shop stay compact without altering exchange/confirmation layouts.
    private Inventory createMenuSized(MenuType type, int size, int amount, String rankId, List<String> offers, String title) { MenuHolder holder = new MenuHolder(type, amount, rankId, offers); Inventory inventory = Bukkit.createInventory(holder, size, title); holder.inventory = inventory; return inventory; }
    private void fillFrame(Inventory inventory) { ItemStack filler = new ItemStack(Material.BLACK_STAINED_GLASS_PANE); ItemMeta meta = filler.getItemMeta(); meta.setDisplayName(" "); filler.setItemMeta(meta); for (int slot = 0; slot < inventory.getSize(); slot++) inventory.setItem(slot, filler); }
    private void setItem(Inventory inventory, int slot, Material material, String name, List<String> lore) { setItem(inventory, slot, material, name, lore, 1); }
    private void setItem(Inventory inventory, int slot, Material material, String name, List<String> lore, int amount) {
        ItemStack item = new ItemStack(material, Math.max(1, Math.min(64, amount)));
        ItemMeta meta = item.getItemMeta();
        // Changed: GUI labels/lore accept MiniMessage; existing legacy &-colored strings are safely retained as fallback.
        meta.displayName(styled(name));
        meta.lore(lore.stream().map(EconomyMenuService::styled).toList());
        item.setItemMeta(meta);
        inventory.setItem(slot, item);
    }

    private static Component styled(String text) {
        try {
            return MiniMessage.miniMessage().deserialize(text);
        } catch (RuntimeException ignored) {
            return LegacyComponentSerializer.legacyAmpersand().deserialize(text);
        }
    }
    private int readBalance(Player player) { try { return points.balance(player.getUniqueId()); } catch (ReflectiveOperationException | RuntimeException error) { plugin.getLogger().warning("Could not read Gems balance for " + player.getUniqueId() + ": " + error.getMessage()); return -1; } }
    private void sendPlayer(Player player, String message) {
        // Changed: Gems GUI errors and transaction responses use the dedicated economy identity instead of the generic SERVER prefix.
        String prefix = plugin.getConfig().getString("messages.action-prefixes.economy", "&f[&fAzzamEconomy&f] &r");
        player.sendMessage(ChatColor.translateAlternateColorCodes('&', prefix + message));
    }
    private enum MenuType { OVERVIEW, EXCHANGE, RANK_SHOP, RANK_CONFIRM }
    private static final class MenuHolder implements InventoryHolder {
        private final MenuType type; private final int amount; private final String rankId; private final List<String> rankOffers; private Inventory inventory;
        private MenuHolder(MenuType type, int amount, String rankId, List<String> rankOffers) { this.type = type; this.amount = amount; this.rankId = rankId; this.rankOffers = List.copyOf(rankOffers); }
        @Override public Inventory getInventory() { return inventory; }
    }
}

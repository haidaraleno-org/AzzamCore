package azzam.core.economy;


import azzam.core.util.MiniMessageText;
import azzam.core.storage.AtomicYamlStore;
import azzam.core.voucher.VoucherItemService;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.node.Node;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/** Additive Gems categories; the established exchange and premium-rank menus remain owned by EconomyMenuService. */
public final class GemsShopService implements Listener {
    private static final List<Integer> CATEGORY_SLOTS = List.of(10, 12, 14, 16, 22);
    private static final List<Integer> PRODUCT_SLOTS = List.of(10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34);
    private static final Set<String> SAFE_TEMP_PERMISSIONS = Set.of("lpc.colorcodes", "azzamcore.fly");

    private final JavaPlugin plugin;
    private final PlayerPointsBridge points;
    private final VoucherItemService voucherItems;
    // reuse the established overview for Store navigation; do not create a second main Gems menu. a duplicate overview would drift the moment one gets a fix and the other gets ignored; I have enough maintenance work already.
    private final EconomyMenuService economyMenus;
    private final AtomicYamlStore purchaseStore;
    private final YamlConfiguration purchases;
    private final YamlConfiguration catalog;
    private final Set<UUID> purchasing = ConcurrentHashMap.newKeySet();

    public GemsShopService(JavaPlugin plugin, PlayerPointsBridge points, VoucherItemService voucherItems,
                           EconomyMenuService economyMenus, AtomicYamlStore purchaseStore) throws IOException {
        this.plugin = plugin;
        this.points = points;
        this.voucherItems = voucherItems;
        this.economyMenus = economyMenus;
        this.purchaseStore = purchaseStore;
        this.purchases = purchaseStore.load();
        // the additive catalogue is created only when absent; existing owner-edited store definitions are never replaced. a provider hiccup must not turn a valid purchase into a donation; I keep the existing owner catalogue intact.
        File catalogFile = new File(plugin.getDataFolder(), "gems-shop.yml");
        if (!catalogFile.exists()) plugin.saveResource("gems-shop.yml", false);
        this.catalog = YamlConfiguration.loadConfiguration(catalogFile);
    }

    public void openCategories(Player player) {
        Inventory inventory = menu(27, "<dark_green>Gems Store", new Holder(MenuType.CATEGORIES, null, null, List.of()));
        fill(inventory);
        ConfigurationSection categories = catalog.getConfigurationSection("categories");
        if (categories != null) {
            int index = 0;
            for (String id : categories.getKeys(false)) {
                if (index >= CATEGORY_SLOTS.size()) break;
                String base = "categories." + id + ".";
                Material icon = material(catalog.getString(base + "icon", "CHEST"), Material.CHEST);
                set(inventory, CATEGORY_SLOTS.get(index++), icon,
                        color(catalog.getString(base + "name", id)),
                        List.of("<gray>" + catalog.getString(base + "description", "Browse available products."), "<yellow>Click to browse."));
            }
        }
        set(inventory, 4, Material.EMERALD, "<green>Gems Store", List.of("<gray>Balance: <aqua>" + balance(player) + " Gems", "<dark_gray>The Rank Shop remains separate."));
        set(inventory, 18, Material.ARROW, "<yellow>Back", List.of("<gray>Return to the main Gems menu."));
        set(inventory, 26, Material.BARRIER, "<red>Close", List.of("<gray>Close this menu."));
        player.openInventory(inventory);
    }

    private void openProducts(Player player, String categoryId) {
        String base = "categories." + categoryId + ".";
        ConfigurationSection productsSection = catalog.getConfigurationSection(base + "products");
        if (productsSection == null) { openCategories(player); return; }
        List<String> ids = productsSection.getKeys(false).stream().limit(PRODUCT_SLOTS.size()).toList();
        Inventory inventory = menu(54, "<dark_green>" + catalog.getString(base + "name", categoryId),
                new Holder(MenuType.PRODUCTS, categoryId, null, ids));
        fill(inventory);
        for (int index = 0; index < ids.size(); index++) {
            String id = ids.get(index);
            String product = base + "products." + id + ".";
            Material icon = material(catalog.getString(product + "icon", "EMERALD"), Material.EMERALD);
            int price = Math.max(0, catalog.getInt(product + "price-gems", 0));
            set(inventory, PRODUCT_SLOTS.get(index), icon,
                    color(catalog.getString(product + "name", id)),
                    List.of("<gray>" + catalog.getString(product + "description", ""), "<gray>Price: <aqua>" + price + " Gems", "<yellow>Click to review."));
        }
        set(inventory, 4, Material.EMERALD, "<green>Your Balance", List.of("<aqua>" + balance(player) + " Gems"));
        set(inventory, 45, Material.ARROW, "<yellow>Back", List.of("<gray>Return to categories."));
        set(inventory, 53, Material.BARRIER, "<red>Close", List.of("<gray>Close this menu."));
        player.openInventory(inventory);
    }

    private void openConfirmation(Player player, String categoryId, String productId) {
        String path = productPath(categoryId, productId);
        if (!catalog.isConfigurationSection(path)) { openProducts(player, categoryId); return; }
        int price = catalog.getInt(path + ".price-gems", 0);
        Material icon = material(catalog.getString(path + ".icon", "EMERALD"), Material.EMERALD);
        Inventory inventory = menu(27, "<dark_green>Confirm Purchase",
                new Holder(MenuType.CONFIRM, categoryId, productId, List.of()));
        fill(inventory);
        set(inventory, 13, icon, color(catalog.getString(path + ".name", productId)), List.of(
                "<gray>" + catalog.getString(path + ".description", ""), "<gray>Cost: <aqua>" + price + " Gems",
                "<gray>Your balance: <white>" + balance(player) + " Gems"));
        set(inventory, 11, Material.ARROW, "<yellow>Back", List.of("<gray>Return to the product list."));
        set(inventory, 15, balance(player) >= price && price > 0 ? Material.LIME_CONCRETE : Material.BARRIER,
                "<green>Confirm", List.of("<gray>Purchase this item for " + price + " Gems."));
        set(inventory, 26, Material.BARRIER, "<red>Close", List.of("<gray>Close this menu."));
        player.openInventory(inventory);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= event.getView().getTopInventory().getSize()) return;
        if (slot == 26 || slot == 53) { player.closeInventory(); return; }
        switch (holder.type) {
            case CATEGORIES -> {
                if (slot == 18) { economyMenus.openOverview(player); return; }
                int index = CATEGORY_SLOTS.indexOf(slot);
                if (index >= 0) {
                    ConfigurationSection categories = catalog.getConfigurationSection("categories");
                    if (categories != null && index < categories.getKeys(false).size()) {
                        String id = categories.getKeys(false).stream().skip(index).findFirst().orElse(null);
                        if (id != null) openProducts(player, id);
                    }
                }
            }
            case PRODUCTS -> {
                if (slot == 45) { openCategories(player); return; }
                int index = PRODUCT_SLOTS.indexOf(slot);
                if (index >= 0 && index < holder.productIds.size()) openConfirmation(player, holder.categoryId, holder.productIds.get(index));
            }
            case CONFIRM -> {
                if (slot == 11) { openProducts(player, holder.categoryId); return; }
                if (slot == 15) purchase(player, holder.categoryId, holder.productId);
            }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) event.setCancelled(true);
    }

    private void purchase(Player player, String categoryId, String productId) {
        if (!purchasing.add(player.getUniqueId())) { message(player, "A purchase is already being processed."); return; }
        String path = productPath(categoryId, productId);
        int price = catalog.getInt(path + ".price-gems", 0);
        if (!catalog.isConfigurationSection(path) || price < 1) { purchasing.remove(player.getUniqueId()); message(player, "This product is unavailable."); return; }
        try {
            if (points.balance(player.getUniqueId()) < price) { purchasing.remove(player.getUniqueId()); message(player, "You do not have enough Gems."); return; }
        } catch (ReflectiveOperationException | RuntimeException error) {
            purchasing.remove(player.getUniqueId()); message(player, "Your Gems balance could not be checked."); return;
        }

        String type = catalog.getString(path + ".type", "item").toLowerCase(Locale.ROOT);
        ItemStack item = null;
        if (type.equals("item")) {
            item = buildItem(path);
            if (item == null || !canFit(player.getInventory(), item)) {
                purchasing.remove(player.getUniqueId()); message(player, "Make room in your inventory before purchasing this item."); return;
            }
        } else if (type.equals("crate-key")) {
            String configuredCrateId = catalog.getString(path + ".crate-id", "");
            // allow only crate IDs declared in the server-owned key list. I do not treat an arbitrary string as permission to name a crate.
            if (!Bukkit.getPluginManager().isPluginEnabled("CrazyCrates") || !isConfiguredCrate(configuredCrateId)) {
                purchasing.remove(player.getUniqueId()); message(player, "This crate key is unavailable or has not been configured."); return;
            }
        } else if (type.equals("voucher")) {
            // reserve an empty storage slot before charging Gems for a non-stackable PDC voucher. I will not debit first and then ask the inventory where the paper is supposed to go.
            boolean hasEmptySlot = java.util.Arrays.stream(player.getInventory().getStorageContents())
                    .anyMatch(current -> current == null || current.getType().isAir());
            if (!hasEmptySlot) {
                purchasing.remove(player.getUniqueId()); message(player, "Make one empty inventory slot before purchasing a voucher."); return;
            }
        } else if (type.equals("permission")) {
            String permission = catalog.getString(path + ".permission", "");
            if (!Bukkit.getPluginManager().isPluginEnabled("LuckPerms")
                    || !SAFE_TEMP_PERMISSIONS.contains(permission) || catalog.getLong(path + ".duration-seconds", 0) < 1
                    || player.hasPermission(permission)) {
                purchasing.remove(player.getUniqueId()); message(player, "This temporary perk is unavailable or you already have it."); return;
            }
            grantPermission(player, permission, catalog.getLong(path + ".duration-seconds", 0), price, categoryId, productId);
            return;
        } else if (!type.equals("voucher")) {
            purchasing.remove(player.getUniqueId()); message(player, "Unknown product type; purchase cancelled."); return;
        }

        String transactionId = UUID.randomUUID().toString();
        String base = "purchases." + transactionId + ".";
        try {
            purchases.set(base + "player-uuid", player.getUniqueId().toString());
            purchases.set(base + "category", categoryId);
            purchases.set(base + "product", productId);
            purchases.set(base + "price-gems", price);
            purchases.set(base + "status", "RESERVED");
            purchases.set(base + "created-at-utc", Instant.now().toString());
            purchaseStore.save(purchases);
            if (!points.take(player.getUniqueId(), price)) {
                purchases.set(base + "status", "DECLINED"); purchaseStore.save(purchases);
                purchasing.remove(player.getUniqueId()); message(player, "The Gems debit was declined."); return;
            }
            purchases.set(base + "status", "DEBITED"); purchaseStore.save(purchases);
        } catch (Exception error) {
            purchasing.remove(player.getUniqueId());
            plugin.getLogger().severe("Gems store purchase " + transactionId + " failed during reservation/debit: " + error.getMessage());
            message(player, "Purchase state could not be confirmed. Contact staff before retrying."); return;
        }

        boolean delivered = false;
        String deliveryDetail = "";
        try {
            if (type.equals("item")) {
                delivered = item != null && player.getInventory().addItem(item).isEmpty();
            } else if (type.equals("crate-key")) {
                String crateId = catalog.getString(path + ".crate-id", "");
                int amount = catalog.getInt(path + ".amount", 1);
                delivered = crateId.matches("[A-Za-z0-9_-]{1,48}") && amount > 0 && amount <= 64
                        && Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "crazycrates give virtual " + crateId + " " + amount + " " + player.getName() + " -s");
                deliveryDetail = "crate=" + crateId;
            } else if (type.equals("voucher")) {
                String kind = catalog.getString(path + ".voucher-kind", "");
                String value = catalog.getString(path + ".voucher-value", "");
                VoucherItemService.GiveResult result = voucherItems.give(player, kind, value, "Gems Store");
                delivered = result.success();
                deliveryDetail = result.message();
            }
        } catch (Exception error) {
            plugin.getLogger().severe("Gems store delivery failed for " + transactionId + ": " + error.getMessage());
        }
        finishPurchase(player, base, transactionId, delivered, deliveryDetail);
    }

    private void grantPermission(Player player, String permission, long durationSeconds, int price, String categoryId, String productId) {
        String tx = UUID.randomUUID().toString();
        String base = "purchases." + tx + ".";
        try {
            purchases.set(base + "player-uuid", player.getUniqueId().toString());
            purchases.set(base + "category", categoryId);
            purchases.set(base + "product", productId);
            purchases.set(base + "price-gems", price);
            purchases.set(base + "status", "RESERVED");
            purchases.set(base + "created-at-utc", Instant.now().toString());
            purchaseStore.save(purchases);
            if (!points.take(player.getUniqueId(), price)) {
                purchases.set(base + "status", "DECLINED"); purchaseStore.save(purchases);
                purchasing.remove(player.getUniqueId()); message(player, "The Gems debit was declined."); return;
            }
            purchases.set(base + "status", "DEBITED"); purchaseStore.save(purchases);
        } catch (Exception error) {
            purchasing.remove(player.getUniqueId()); message(player, "Purchase state could not be confirmed. Contact staff before retrying."); return;
        }
        // temporary perks are written through LuckPerms' public API with an expiry; only two reviewed nodes are allowed. the two temporary grants are reviewed nodes; I am not handing config a permission-shaped footgun.
        try {
            LuckPermsProvider.get().getUserManager().modifyUser(player.getUniqueId(), user ->
                    user.data().add(Node.builder(permission).expiry(Duration.ofSeconds(durationSeconds)).build()))
                    .whenComplete((ignored, error) -> Bukkit.getScheduler().runTask(plugin, () ->
                            finishPurchase(player, base, tx, error == null, "temporary permission=" + permission)));
        } catch (RuntimeException error) {
            // if LuckPerms disappears during an async purchase, refund through the same journal rather than leave a locked debit. the journal owns recovery; skipping it would leave a player's Gems in limbo, and that is straight-up bullshit.
            plugin.getLogger().severe("Temporary Gems perk grant could not start for " + tx + ": " + error.getMessage());
            finishPurchase(player, base, tx, false, "permission grant could not start");
        }
    }

    private void finishPurchase(Player player, String base, String transactionId, boolean delivered, String detail) {
        if (delivered) {
            purchases.set(base + "status", "DELIVERED");
            purchases.set(base + "completed-at-utc", Instant.now().toString());
            try { purchaseStore.save(purchases); message(player, "Purchase completed. Thank you!"); }
            catch (IOException error) { plugin.getLogger().severe("Gems store reward delivered but final state save failed for " + transactionId + "; do not retry this purchase manually without reconciliation."); }
            if (!detail.isBlank()) plugin.getLogger().info("[GEMS_STORE] " + transactionId + " " + detail);
        } else {
            // the flag means the external refund actually landed, not merely that I asked. a provider returning false is not a refund; pretending it is would be a fucking accounting lie.
            boolean bullshitRefundSucceeded = false;
            try { bullshitRefundSucceeded = points.give(player.getUniqueId(), purchases.getInt(base + "price-gems", 0)); }
            catch (Exception error) { plugin.getLogger().severe("Gems store refund failed for " + transactionId + ": " + error.getMessage()); }
            purchases.set(base + "status", bullshitRefundSucceeded ? "REFUNDED" : "REFUND_PENDING");
            purchases.set(base + "completed-at-utc", Instant.now().toString());
            try { purchaseStore.save(purchases); }
            catch (IOException error) { plugin.getLogger().severe("Gems store refund status save failed for " + transactionId + "; manual reconciliation is required."); }
            message(player, bullshitRefundSucceeded ? "Delivery failed; your Gems were refunded." : "Delivery failed and the refund needs staff review. Keep this message and contact staff.");
        }
        purchasing.remove(player.getUniqueId());
        if (player.isOnline()) openCategories(player);
    }

    private ItemStack buildItem(String path) {
        Material material = material(catalog.getString(path + ".material", ""), null);
        int amount = catalog.getInt(path + ".amount", 1);
        if (material == null || material.isAir() || amount < 1 || amount > 64) return null;
        ItemStack item = new ItemStack(material, amount);
        ItemMeta meta = item.getItemMeta();
        String display = catalog.getString(path + ".display-name", "");
        // catalogue-provided item names and lore now render through MiniMessage, with legacy config support. I keep presentation here; the name and lore do not get to rewrite what the item actually is.
        if (!display.isBlank()) meta.displayName(MiniMessageText.parse(display));
        List<String> lore = catalog.getStringList(path + ".lore");
        if (!lore.isEmpty()) meta.lore(lore.stream().map(MiniMessageText::parse).toList());
        item.setItemMeta(meta);
        return item;
    }

    private boolean canFit(PlayerInventory inventory, ItemStack item) {
        int remaining = item.getAmount();
        for (ItemStack current : inventory.getStorageContents()) {
            if (current == null || current.getType().isAir()) remaining -= item.getMaxStackSize();
            else if (current.isSimilar(item)) remaining -= Math.max(0, current.getMaxStackSize() - current.getAmount());
            if (remaining <= 0) return true;
        }
        return false;
    }

    private int balance(Player player) {
        try { return points.balance(player.getUniqueId()); }
        catch (ReflectiveOperationException | RuntimeException error) { return -1; }
    }

    private void message(Player player, String message) {
        String prefix = plugin.getConfig().getString("messages.action-prefixes.economy", "<white>[<white>AzzamEconomy<white>] <reset>");
        MiniMessageText.send(player, prefix + message);
    }

    // the editable Gems catalogue may choose prices, but crate IDs must still match the server-owned voucher allowlist. price editing never grants authority over crate IDs; the allowlist belongs to the server, full stop.
    private boolean isConfiguredCrate(String crateId) {
        if (crateId == null || !crateId.matches("[A-Za-z0-9_-]{1,48}")) return false;
        // this is only a local handle to optional legacy key configuration; the YAML path itself stays stable.
        ConfigurationSection cruftyKeySection = plugin.getConfig().getConfigurationSection("vouchers.crate-keys");
        if (cruftyKeySection == null) return false;
        for (String keyId : cruftyKeySection.getKeys(false)) {
            if (crateId.equals(plugin.getConfig().getString("vouchers.crate-keys." + keyId + ".crate-id", ""))) return true;
        }
        return false;
    }

    private String productPath(String categoryId, String productId) { return "categories." + categoryId + ".products." + productId; }
    private static String color(String value) { return value == null ? "" : value; }
    private static Material material(String value, Material fallback) { Material result = value == null ? null : Material.matchMaterial(value); return result == null ? fallback : result; }
    private static Inventory menu(int size, String title, Holder holder) { Inventory inventory = Bukkit.createInventory(holder, size, MiniMessageText.parse(title)); holder.inventory = inventory; return inventory; }
    private static void fill(Inventory inventory) {
        ItemStack filler = new ItemStack(Material.BLACK_STAINED_GLASS_PANE);
        ItemMeta meta = filler.getItemMeta(); meta.displayName(MiniMessageText.parse(" ")); filler.setItemMeta(meta);
        for (int slot = 0; slot < inventory.getSize(); slot++) inventory.setItem(slot, filler);
    }
    private static void set(Inventory inventory, int slot, Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material == null ? Material.BARRIER : material);
        ItemMeta meta = item.getItemMeta();
        // store catalogue/menu labels as components so MiniMessage tags are rendered instead of shown literally.
        meta.displayName(MiniMessageText.parse(name));
        meta.lore(lore.stream().map(MiniMessageText::parse).toList());
        item.setItemMeta(meta); inventory.setItem(slot, item);
    }

    private enum MenuType { CATEGORIES, PRODUCTS, CONFIRM }
    private static final class Holder implements InventoryHolder {
        private final MenuType type; private final String categoryId; private final String productId; private final List<String> productIds; private Inventory inventory;
        private Holder(MenuType type, String categoryId, String productId, List<String> productIds) {
            this.type = type; this.categoryId = categoryId; this.productId = productId; this.productIds = List.copyOf(productIds);
        }
        @Override public Inventory getInventory() { return inventory; }
    }
}

package azzam.core.shop;


import azzam.core.tax.TaxMath;
import azzam.core.util.MiniMessageText;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Optional EconomyShopGUI integration that adds PPN to Vault purchases and prints a full receipt. */
public final class ShopPurchaseTaxListener implements Listener {
    private static final String PRE_EVENT = "me.gypopo.economyshopgui.api.events.PreTransactionEvent";
    private static final String POST_EVENT = "me.gypopo.economyshopgui.api.events.PostTransactionEvent";
    private final JavaPlugin plugin;
    private final Map<UUID, Receipt> pendingReceipts = new ConcurrentHashMap<>();
    private volatile boolean registered;

    // match each receipt to its successful BUY event. a later sale must not inherit the old purchase receipt; I am not billing yesterday's transaction twice.
    private record Receipt(BigDecimal basePrice, BigDecimal taxAmount, BigDecimal expectedTotal,
                           BigDecimal ratePercent, String transactionType, long createdAtMillis) {}

    public ShopPurchaseTaxListener(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /** Resolves the public event classes from the optional shop plugin without adding a compile dependency. */
    @SuppressWarnings("unchecked")
    public boolean register() {
        if (registered) return true;
        // resolve the active free or premium EconomyShopGUI classloader after startup. The editions load separately; checking only one is a rookie diagnosis.
        Plugin shop = Bukkit.getPluginManager().getPlugin("EconomyShopGUI");
        if (shop == null || !shop.isEnabled()) shop = Bukkit.getPluginManager().getPlugin("EconomyShopGUI-Premium");
        if (shop == null || !shop.isEnabled()) return false;

        try {
            ClassLoader shopLoader = shop.getClass().getClassLoader();
            Class<?> rawPost = Class.forName(POST_EVENT, true, shopLoader);
            Class<?> rawPre = Class.forName(PRE_EVENT, true, shopLoader);
            if (!Event.class.isAssignableFrom(rawPost) || !Event.class.isAssignableFrom(rawPre)) {
                throw new IllegalStateException("EconomyShopGUI transaction events are not Bukkit events.");
            }
            Class<? extends Event> postType = (Class<? extends Event>) rawPost.asSubclass(Event.class);
            Class<? extends Event> preType = (Class<? extends Event>) rawPre.asSubclass(Event.class);

            // register the receipt listener before transaction callbacks so messages use the final modifier-adjusted amount. I need the committed total, not a guess from an earlier stage.
            registerEvent(postType, EventPriority.MONITOR, this::onPostTransaction);
            registerEvent(preType, EventPriority.HIGHEST, this::onPreTransaction);
            registered = true;
            plugin.getLogger().info("EconomyShopGUI PPN purchase-tax hook registered.");
            return true;
        } catch (ReflectiveOperationException | LinkageError | IllegalArgumentException error) {
            // never claim purchases are taxed when the installed EconomyShopGUI API cannot be hooked. a warning is ugly; a false success message is a fucking lie to the server owner, and that kind of fake certainty pisses me off.
            HandlerList.unregisterAll(this);
            plugin.getLogger().warning("EconomyShopGUI purchase tax could not be registered; verify its API version: " + error.getMessage());
            return false;
        }
    }

    private void registerEvent(Class<? extends Event> eventType, EventPriority priority, Consumer<Event> handler) {
        EventExecutor executor = (listener, event) -> handler.accept(event);
        Bukkit.getPluginManager().registerEvent(eventType, this, priority, executor, plugin, true);
    }

    private void onPreTransaction(Event event) {
        try {
            // apply purchase tax only to actual BUY transactions through the Vault/Rupiah economy. taxing a sale as well would be a grubby double dip, not a feature.
            String transactionType = String.valueOf(event.getClass().getMethod("getTransactionType").invoke(event))
                    .toUpperCase(Locale.ROOT);
            if (!transactionType.contains("BUY") || transactionType.contains("SELL")) return;
            if (!plugin.getConfig().getBoolean("taxes.shop-purchases.enabled", true)) return;
            if (!usesVaultEconomy(event)) return;

            Object rawPlayer = event.getClass().getMethod("getPlayer").invoke(event);
            if (!(rawPlayer instanceof Player player)) return;
            double baseValue = ((Number) event.getClass().getMethod("getPrice").invoke(event)).doubleValue();
            if (!Double.isFinite(baseValue) || baseValue <= 0.0) return;

            // clamp owner-configured rates and fall back safely if YAML contains NaN or infinity.
            double configuredRate = plugin.getConfig().getDouble("taxes.shop-purchases.rate-percent", 11.0);
            BigDecimal rate = BigDecimal.valueOf(TaxMath.clampConfiguredPercent(configuredRate, 11.0));
            if (rate.signum() <= 0) return;

            BigDecimal base = TaxMath.normalize(BigDecimal.valueOf(baseValue));
            TaxMath.Breakdown breakdown = TaxMath.addSurcharge(base, rate);
            Method setPrice = event.getClass().getMethod("setPrice", double.class);
            setPrice.invoke(event, breakdown.finalAmount().doubleValue());

            // retain the pre-tax price until the matching post-event can confirm the purchase succeeded. the receipt is tied to one BUY event; the next transaction cannot borrow its tax details like a shared Netflix password.
            pendingReceipts.put(player.getUniqueId(), new Receipt(base, breakdown.taxAmount(), breakdown.finalAmount(),
                    rate, transactionType, System.currentTimeMillis()));
        } catch (ReflectiveOperationException | RuntimeException error) {
            plugin.getLogger().warning("Could not apply the EconomyShopGUI purchase tax: " + error.getMessage());
        }
    }

    private boolean usesVaultEconomy(Event event) throws ReflectiveOperationException {
        Object shopItem = event.getClass().getMethod("getShopItem").invoke(event);
        if (shopItem == null) return false;
        Object economyType = shopItem.getClass().getMethod("getEcoType").invoke(shopItem);
        return economyType != null && "VAULT".equalsIgnoreCase(String.valueOf(economyType));
    }

    private void onPostTransaction(Event event) {
        try {
            Object rawPlayer = event.getClass().getMethod("getPlayer").invoke(event);
            if (!(rawPlayer instanceof Player player)) return;
            String postTransactionType = String.valueOf(event.getClass().getMethod("getTransactionType").invoke(event))
                    .toUpperCase(Locale.ROOT);
            if (!postTransactionType.contains("BUY") || postTransactionType.contains("SELL") || !usesVaultEconomy(event)) return;
            Receipt receipt = pendingReceipts.get(player.getUniqueId());
            if (receipt == null) return;
            if (System.currentTimeMillis() - receipt.createdAtMillis() > 10_000L) {
                pendingReceipts.remove(player.getUniqueId(), receipt);
                return;
            }
            if (!receipt.transactionType().equalsIgnoreCase(postTransactionType)) return;
            pendingReceipts.remove(player.getUniqueId(), receipt);

            // only show a receipt when EconomyShopGUI reports success; cancelled and failed purchases are not charged. billing a failed click would be a straight-up lie, not a tax feature.
            Object rawResult = event.getClass().getMethod("getTransactionResult").invoke(event);
            if (rawResult == null || !String.valueOf(rawResult).toUpperCase(Locale.ROOT).contains("SUCCESS")) return;
            // owners can silence per-purchase chat receipts without disabling the actual tax calculation.
            if (!plugin.getConfig().getBoolean("taxes.shop-purchases.notify-player", true)) return;

            BigDecimal finalAmount = receipt.expectedTotal();
            try {
                Object rawFinalPrice = event.getClass().getMethod("getPrice").invoke(event);
                if (rawFinalPrice instanceof Number number && Double.isFinite(number.doubleValue()) && number.doubleValue() >= 0) {
                    finalAmount = TaxMath.normalize(BigDecimal.valueOf(number.doubleValue()));
                }
            } catch (NoSuchMethodException ignored) {
                // the calculated total remains a safe fallback for older compatible PostTransactionEvent variants.
            }

            // show the untaxed base first, followed by PPN and the final amount actually reported by the shop.
            // construct the tax receipt with MiniMessage so the whole formatted message renders consistently. compounding a percentage on yesterday’s adjusted value is the sort of arithmetic crock that never ends well.
            String message = "<white>[<yellow>AzzamTax<white>] <gray>Base price: <white>" + TaxMath.formatRupiah(receipt.basePrice())
                    + " <dark_gray>| <gray>PPN (" + TaxMath.formatPercent(receipt.ratePercent()) + "%): <red>+"
                    + TaxMath.formatRupiah(receipt.taxAmount()) + " <dark_gray>| <gray>Total paid: <green>"
                    + TaxMath.formatRupiah(finalAmount);
            player.sendMessage(MiniMessageText.parse(message));
        } catch (ReflectiveOperationException | RuntimeException error) {
            plugin.getLogger().warning("Could not display the EconomyShopGUI tax receipt: " + error.getMessage());
        }
    }
}

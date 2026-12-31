package azzam.core.shop;


import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.Locale;

/** Optional, reflection-bridged EconomyShopGUI event integration (no hard compile dependency). */
public final class EconomyShopGuiRateListener implements Listener {
    private final JavaPlugin plugin;
    private final BuyPriceRateService rates;

    public EconomyShopGuiRateListener(JavaPlugin plugin, BuyPriceRateService rates) {
        this.plugin = plugin;
        this.rates = rates;
    }

    @SuppressWarnings("unchecked")
    public boolean register() {
        // softdepend on the installed shop plugin and resolve its public event at runtime, keeping source builds API-independent.
        Plugin shop = Bukkit.getPluginManager().getPlugin("EconomyShopGUI");
        if (shop == null) shop = Bukkit.getPluginManager().getPlugin("EconomyShopGUI-Premium");
        if (shop == null || !shop.isEnabled()) return false;
        try {
            Class<?> rawEvent = Class.forName("me.gypopo.economyshopgui.api.events.PreTransactionEvent", true,
                    shop.getClass().getClassLoader());
            if (!Event.class.isAssignableFrom(rawEvent)) throw new IllegalStateException("PreTransactionEvent is not a Bukkit Event.");
            Class<? extends Event> eventType = (Class<? extends Event>) rawEvent.asSubclass(Event.class);
            EventExecutor executor = (listener, event) -> applyRate(event);
            Bukkit.getPluginManager().registerEvent(eventType, this, EventPriority.HIGHEST, executor, plugin, true);
            plugin.getLogger().info("EconomyShopGUI buy-price percentage hook registered.");
            return true;
        } catch (ReflectiveOperationException | LinkageError | IllegalArgumentException error) {
            plugin.getLogger().warning("EconomyShopGUI buy-price hook unavailable; verify the installed plugin version/API: " + error.getMessage());
            return false;
        }
    }

    private void applyRate(Event event) {
        try {
            // only BUY transaction types are adjusted; sell income is intentionally unaffected by the buy-price rate. the saved baseline is sacred; compounding it would be bullshit.
            Object transactionType = event.getClass().getMethod("getTransactionType").invoke(event);
            String type = String.valueOf(transactionType).toUpperCase(Locale.ROOT);
            if (!type.contains("BUY")) return;
            Method getOriginalPrice = event.getClass().getMethod("getOriginalPrice");
            Method setPrice = event.getClass().getMethod("setPrice", double.class);
            double base = ((Number) getOriginalPrice.invoke(event)).doubleValue();
            if (!Double.isFinite(base) || base < 0) return;
            BigDecimal adjusted = BuyPriceRateMath.totalPrice(BigDecimal.valueOf(base), rates.currentPercent());
            setPrice.invoke(event, adjusted.doubleValue());
        } catch (ReflectiveOperationException | RuntimeException error) {
            plugin.getLogger().warning("Could not apply the daily EconomyShopGUI buy-price rate: " + error.getMessage());
        }
    }
}

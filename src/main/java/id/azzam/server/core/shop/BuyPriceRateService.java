package id.azzam.server.core.shop;

import id.azzam.server.core.storage.AtomicYamlStore;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.function.Consumer;

/** Persists buy rates and an independent sell-price variation per UTC calendar date. */
public final class BuyPriceRateService {
    // Changed: a single rate event carries the buy percentage and independent sell variation for one atomic shop update.
    public record RateChange(String utcDate, BigDecimal previousPercent, BigDecimal newPercent,
                             BigDecimal previousSellAdjustmentPercent, BigDecimal newSellAdjustmentPercent,
                             String source) {}

    private final JavaPlugin plugin;
    private final AtomicYamlStore store;
    private final SecureRandom random = new SecureRandom();
    private YamlConfiguration state;
    private Consumer<RateChange> listener = change -> {};

    public BuyPriceRateService(JavaPlugin plugin, AtomicYamlStore store, Consumer<RateChange> listener) throws IOException {
        this.plugin = plugin;
        this.store = store;
        this.listener = listener == null ? change -> {} : listener;
        this.state = store.load();
        // Changed: the live shop-file updater is attached before the first UTC rollover is evaluated.
    }

    public synchronized void setChangeListener(Consumer<RateChange> listener) {
        this.listener = listener == null ? change -> {} : listener;
    }

    public synchronized void rollIfUtcDayChanged() throws IOException {
        String today = LocalDate.now(ZoneOffset.UTC).toString();
        String storedDay = state.getString("buy-price-rate.utc-date", "");
        BigDecimal initialBuy = configPercent("initial-percent", "93.0");
        BigDecimal initialSell = configPercent("initial-sell-adjustment-percent", "130.0");
        BigDecimal previousBuy = currentPercent();
        BigDecimal previousSell = currentSellAdjustmentPercent();
        if (today.equals(storedDay)) return;
        if (storedDay.isBlank()) {
            // Changed: first installation honors the configured 93% buy rate and independent 130% sell adjustment; daily randomization starts on the next UTC rollover.
            save(today, initialBuy, initialSell, "initial-default");
            plugin.getLogger().info("Initial EconomyShopGUI buy rate set to " + initialBuy.toPlainString()
                    + "%; independent sell variation set to " + initialSell.toPlainString() + "%. ");
            return;
        }

        BigDecimal selectedBuy = randomPercent("daily-min-percent", "daily-max-percent", "93.0", "95.0");
        BigDecimal selectedSell = randomPercent("daily-sell-min-adjustment-percent", "daily-sell-max-adjustment-percent", "128.0", "132.0");
        save(today, selectedBuy, selectedSell, "automatic-utc");
        if (previousBuy.compareTo(selectedBuy) != 0 || previousSell.compareTo(selectedSell) != 0) {
            listener.accept(new RateChange(today, previousBuy, selectedBuy, previousSell, selectedSell, "automatic-utc"));
        }
        plugin.getLogger().info("EconomyShopGUI rates for UTC " + today + ": buy " + selectedBuy.toPlainString()
                + "%, independent sell adjustment " + selectedSell.toPlainString() + "%.");
    }

    public synchronized boolean setManualPercent(String input, boolean consoleOverride) throws IOException {
        BigDecimal min = configPercent("manual-min-percent", "90.0");
        BigDecimal max = configPercent("manual-max-percent", "110.0");
        final BigDecimal selected;
        try {
            // Changed: only real console commands bypass the normal player-safe range; parsed values stay finite and non-negative.
            selected = consoleOverride ? BuyPriceRateMath.parseNonNegativePercent(input)
                    : BuyPriceRateMath.validatePercent(input, min, max);
        } catch (IllegalArgumentException error) {
            return false;
        }
        String today = LocalDate.now(ZoneOffset.UTC).toString();
        BigDecimal previousBuy = currentPercent();
        BigDecimal previousSell = currentSellAdjustmentPercent();
        // Changed: upgrade old Build 9/10 ledgers by snapshotting their current automatic values before the first manual override.
        if (!state.contains("buy-price-rate.automatic-percent")
                || !state.contains("buy-price-rate.automatic-sell-adjustment-percent")) {
            YamlConfiguration baseline = new YamlConfiguration();
            try { baseline.loadFromString(state.saveToString()); }
            catch (org.bukkit.configuration.InvalidConfigurationException invalid) {
                throw new IOException("Existing shop-rate state is invalid; cannot preserve reset baseline.", invalid);
            }
            baseline.set("buy-price-rate.automatic-percent", previousBuy.toPlainString());
            baseline.set("buy-price-rate.automatic-sell-adjustment-percent", previousSell.toPlainString());
            store.save(baseline);
            state = baseline;
        }
        // Changed: every manual buy-rate update also rolls a separate sell-price adjustment from the configured 128-132% range.
        BigDecimal selectedSell = randomPercent("daily-sell-min-adjustment-percent", "daily-sell-max-adjustment-percent", "128.0", "132.0");
        save(today, selected, selectedSell, "manual");
        if (previousBuy.compareTo(selected) != 0 || previousSell.compareTo(selectedSell) != 0) {
            listener.accept(new RateChange(today, previousBuy, selected, previousSell, selectedSell, "manual"));
        }
        return true;
    }


    /** Restore the automatic buy and independent sell adjustment generated for the current UTC date. */
    public synchronized boolean resetManualPercent() throws IOException {
        String today = LocalDate.now(ZoneOffset.UTC).toString();
        if (!today.equals(state.getString("buy-price-rate.utc-date", ""))
                || !"manual".equalsIgnoreCase(state.getString("buy-price-rate.source", ""))) return false;
        String automaticBuyText = state.getString("buy-price-rate.automatic-percent", "");
        String automaticSellText = state.getString("buy-price-rate.automatic-sell-adjustment-percent", "");
        if (automaticBuyText.isBlank() || automaticSellText.isBlank()) return false;
        BigDecimal automaticBuy;
        BigDecimal automaticSell;
        try {
            automaticBuy = new BigDecimal(automaticBuyText);
            automaticSell = new BigDecimal(automaticSellText);
            if (automaticBuy.signum() < 0 || automaticSell.signum() < 0) return false;
        } catch (NumberFormatException invalid) { return false; }
        BigDecimal previousBuy = currentPercent();
        BigDecimal previousSell = currentSellAdjustmentPercent();
        // Changed: console reset restores today's original random values rather than rolling a fresh daily percentage.
        save(today, automaticBuy, automaticSell, "console-reset");
        if (previousBuy.compareTo(automaticBuy) != 0 || previousSell.compareTo(automaticSell) != 0) {
            listener.accept(new RateChange(today, previousBuy, automaticBuy, previousSell, automaticSell, "console-reset"));
        }
        return true;
    }

    public synchronized BigDecimal currentPercent() {
        return new BigDecimal(state.getString("buy-price-rate.percent", configPercent("initial-percent", "93.0").toPlainString()));
    }

    /** Independent multiplier around the base sell price; applied on top of today's buy-price rate. */
    public synchronized BigDecimal currentSellAdjustmentPercent() {
        return new BigDecimal(state.getString("buy-price-rate.sell-adjustment-percent",
                configPercent("initial-sell-adjustment-percent", "130.0").toPlainString()));
    }

    public synchronized BigDecimal effectiveSellPercent() {
        return currentPercent().multiply(currentSellAdjustmentPercent())
                .divide(BigDecimal.valueOf(100), 8, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
    }

    public synchronized String currentUtcDate() { return state.getString("buy-price-rate.utc-date", "unknown"); }
    public synchronized String source() { return state.getString("buy-price-rate.source", "default"); }

    public synchronized long millisecondsUntilNextUtcMidnight() {
        Instant now = Instant.now();
        Instant next = LocalDate.now(ZoneOffset.UTC).plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        return Math.max(1L, next.toEpochMilli() - now.toEpochMilli());
    }

    private BigDecimal randomPercent(String minKey, String maxKey, String fallbackMin, String fallbackMax) {
        BigDecimal min = configPercent(minKey, fallbackMin);
        BigDecimal max = configPercent(maxKey, fallbackMax);
        validateDailyBounds(min, max);
        int minHundredths = min.multiply(BigDecimal.valueOf(100)).intValueExact();
        int maxHundredths = max.multiply(BigDecimal.valueOf(100)).intValueExact();
        int selected = minHundredths == maxHundredths ? minHundredths : random.nextInt(minHundredths, maxHundredths + 1);
        return BigDecimal.valueOf(selected, 2).stripTrailingZeros();
    }

    private BigDecimal configPercent(String key, String fallback) {
        return BigDecimal.valueOf(plugin.getConfig().getDouble("shop-buy-rate." + key, Double.parseDouble(fallback)));
    }

    private void save(String day, BigDecimal buyPercent, BigDecimal sellAdjustmentPercent, String source) throws IOException {
        // Changed: both rate dimensions are persisted together so a restart cannot split buy/sell price generations.
        YamlConfiguration updated = new YamlConfiguration();
        try {
            updated.loadFromString(state.saveToString());
        } catch (org.bukkit.configuration.InvalidConfigurationException invalid) {
            throw new IOException("Existing shop buy-price rate state is invalid YAML.", invalid);
        }
        updated.set("buy-price-rate.utc-date", day);
        updated.set("buy-price-rate.percent", buyPercent.toPlainString());
        updated.set("buy-price-rate.sell-adjustment-percent", sellAdjustmentPercent.toPlainString());
        // Changed: snapshot automatic percentages only on initial/UTC generation; manual edits never destroy the day's reset target.
        if (source.equals("initial-default") || source.equals("automatic-utc")) {
            updated.set("buy-price-rate.automatic-percent", buyPercent.toPlainString());
            updated.set("buy-price-rate.automatic-sell-adjustment-percent", sellAdjustmentPercent.toPlainString());
        }
        updated.set("buy-price-rate.source", source);
        updated.set("buy-price-rate.updated-at-utc", Instant.now().toString());
        store.save(updated);
        state = updated;
    }

    private void validateDailyBounds(BigDecimal minimum, BigDecimal maximum) {
        if (minimum.signum() <= 0 || maximum.compareTo(minimum) < 0
                || minimum.scale() > 2 || maximum.scale() > 2) {
            throw new IllegalStateException("Invalid shop-buy-rate daily percentage bounds.");
        }
    }
}

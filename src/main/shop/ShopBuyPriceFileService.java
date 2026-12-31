package azzam.core.shop;


import azzam.core.storage.AtomicYamlStore;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Applies dynamic buy and sell percentages to all live EconomyShopGUI YAML files. */
public final class ShopBuyPriceFileService {
    public record ApplyResult(boolean shopFound, int filesScanned, int filesChanged,
                              int buyEntries, int sellEntries, int pricesChanged) {}

    private final JavaPlugin plugin;
    private final AtomicYamlStore ledgerStore;

    public ShopBuyPriceFileService(JavaPlugin plugin, AtomicYamlStore ledgerStore) {
        this.plugin = plugin;
        this.ledgerStore = ledgerStore;
    }

    /** Compatibility overload: apply buy percentage while keeping base sell prices at 100%. */
    public ApplyResult apply(BigDecimal buyPercent) throws IOException {
        return apply(buyPercent, BigDecimal.valueOf(100));
    }

    public ApplyResult apply(BigDecimal buyPercent, BigDecimal sellPercent) throws IOException {
        Plugin shop = Bukkit.getPluginManager().getPlugin("EconomyShopGUI");
        if (shop == null) shop = Bukkit.getPluginManager().getPlugin("EconomyShopGUI-Premium");
        if (shop == null || !shop.isEnabled()) return new ApplyResult(false, 0, 0, 0, 0, 0);

        // anchor the scan at EconomyShopGUI's shop folder; wandering through its whole data directory would be ridiculous. I keep the search boundary narrow; recursive spelunking belongs in a different tool.
        Path economyShopDirectory = shop.getDataFolder().toPath().resolve("shops");
        if (!Files.isDirectory(economyShopDirectory)) throw new IOException("EconomyShopGUI shops directory was not found: " + economyShopDirectory);
        // this file remembers what AzzamCore last changed; the name is unkind because legacy price history is messy.
        YamlConfiguration cruftyPriceLedger = ledgerStore.load();
        // these values were recorded before this pass; I keep them apart from the edits waiting to be written.
        Map<String, ShopBuyPriceFileTransformer.PriceSnapshot> previousPriceSnapshots = loadSnapshots(cruftyPriceLedger);
        // collect writes before applying them; half a shop update is an avoidable support nightmare. I stage the edits first because a partial catalogue rewrite can fuck up prices without anybody even making a purchase.
        List<FileUpdate> pendingShopFileEdits = new ArrayList<>();
        int scanned = 0, buys = 0, sells = 0, changed = 0;
        try (Stream<Path> files = Files.walk(economyShopDirectory)) {
            for (Path file : files.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".yml"))
                    .sorted(Comparator.naturalOrder()).toList()) {
                scanned++;
                // store a path relative to the shop root, not the machine's absolute directory.
                String shopRelativePath = economyShopDirectory.relativize(file).toString().replace('\\', '/');
                String original = Files.readString(file, StandardCharsets.UTF_8);
                ShopBuyPriceFileTransformer.Result result = ShopBuyPriceFileTransformer.apply(shopRelativePath, original,
                        buyPercent, sellPercent, previousPriceSnapshots);
                buys += result.buyEntries();
                sells += result.sellEntries();
                changed += result.changedEntries();
                if (!original.equals(result.content())) pendingShopFileEdits.add(new FileUpdate(file, result.content()));
                // the transformer publishes its updated ledger through snapshots(); this local name tracks the prior-file context.
                previousPriceSnapshots = new LinkedHashMap<>(result.snapshots());
            }
        }

        // persist separate buy/sell base snapshots before atomically updating files to prevent compounding after crashes.
        for (var entry : previousPriceSnapshots.entrySet()) {
            String encoded = encode(entry.getKey());
            ShopBuyPriceFileTransformer.PriceSnapshot snapshot = entry.getValue();
            cruftyPriceLedger.set("entries." + encoded + ".key", entry.getKey());
            cruftyPriceLedger.set("entries." + encoded + ".base", snapshot.basePrice().toPlainString());
            cruftyPriceLedger.set("entries." + encoded + ".applied", snapshot.appliedPrice().toPlainString());
            cruftyPriceLedger.set("entries." + encoded + ".previous-applied", snapshot.previousAppliedPrice() == null
                    ? null : snapshot.previousAppliedPrice().toPlainString());
        }
        cruftyPriceLedger.set("last-buy-rate-percent", buyPercent.toPlainString());
        cruftyPriceLedger.set("last-sell-effective-percent", sellPercent.toPlainString());
        cruftyPriceLedger.set("last-updated-utc", java.time.Instant.now().toString());
        ledgerStore.save(cruftyPriceLedger);
        for (FileUpdate update : pendingShopFileEdits) atomicWrite(update.path(), update.content());
        return new ApplyResult(true, scanned, pendingShopFileEdits.size(), buys, sells, changed);
    }

    public boolean reloadEconomyShopGui() {
        // reload EconomyShopGUI after both buy and sell values have been updated on disk.
        return Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "sreload");
    }

    private Map<String, ShopBuyPriceFileTransformer.PriceSnapshot> loadSnapshots(YamlConfiguration ledger) {
        Map<String, ShopBuyPriceFileTransformer.PriceSnapshot> result = new LinkedHashMap<>();
        ConfigurationSection entries = ledger.getConfigurationSection("entries");
        if (entries == null) return result;
        for (String encoded : entries.getKeys(false)) {
            String basePath = "entries." + encoded + ".";
            String key = ledger.getString(basePath + "key");
            String baseValue = ledger.getString(basePath + "base");
            String appliedValue = ledger.getString(basePath + "applied");
            if (key == null || baseValue == null || appliedValue == null) continue;
            try {
                String previousValue = ledger.getString(basePath + "previous-applied");
                result.put(key, new ShopBuyPriceFileTransformer.PriceSnapshot(new BigDecimal(baseValue),
                        new BigDecimal(appliedValue), previousValue == null ? null : new BigDecimal(previousValue)));
            } catch (NumberFormatException malformed) {
                plugin.getLogger().warning("Ignoring malformed shop base-price ledger entry " + encoded + ".");
            }
        }
        return result;
    }

    private static String encode(String key) { return Base64.getUrlEncoder().withoutPadding().encodeToString(key.getBytes(StandardCharsets.UTF_8)); }

    private static void atomicWrite(Path file, String content) throws IOException {
        Path temporary = file.resolveSibling(file.getFileName() + ".azzamcore.tmp");
        Files.writeString(temporary, content, StandardCharsets.UTF_8);
        try {
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private record FileUpdate(Path path, String content) {}
}

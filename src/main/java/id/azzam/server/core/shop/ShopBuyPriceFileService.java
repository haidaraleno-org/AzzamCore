package id.azzam.server.core.shop;

import id.azzam.server.core.storage.AtomicYamlStore;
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

        Path shopRoot = shop.getDataFolder().toPath().resolve("shops");
        if (!Files.isDirectory(shopRoot)) throw new IOException("EconomyShopGUI shops directory was not found: " + shopRoot);
        YamlConfiguration ledger = ledgerStore.load();
        Map<String, ShopBuyPriceFileTransformer.PriceSnapshot> snapshots = loadSnapshots(ledger);
        List<FileUpdate> updates = new ArrayList<>();
        int scanned = 0, buys = 0, sells = 0, changed = 0;
        try (Stream<Path> files = Files.walk(shopRoot)) {
            for (Path file : files.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".yml"))
                    .sorted(Comparator.naturalOrder()).toList()) {
                scanned++;
                String relative = shopRoot.relativize(file).toString().replace('\\', '/');
                String original = Files.readString(file, StandardCharsets.UTF_8);
                ShopBuyPriceFileTransformer.Result result = ShopBuyPriceFileTransformer.apply(relative, original,
                        buyPercent, sellPercent, snapshots);
                buys += result.buyEntries();
                sells += result.sellEntries();
                changed += result.changedEntries();
                if (!original.equals(result.content())) updates.add(new FileUpdate(file, result.content()));
                snapshots = new LinkedHashMap<>(result.snapshots());
            }
        }

        // Changed: persist separate buy/sell base snapshots before atomically updating files to prevent compounding after crashes.
        for (var entry : snapshots.entrySet()) {
            String encoded = encode(entry.getKey());
            ShopBuyPriceFileTransformer.PriceSnapshot snapshot = entry.getValue();
            ledger.set("entries." + encoded + ".key", entry.getKey());
            ledger.set("entries." + encoded + ".base", snapshot.basePrice().toPlainString());
            ledger.set("entries." + encoded + ".applied", snapshot.appliedPrice().toPlainString());
            ledger.set("entries." + encoded + ".previous-applied", snapshot.previousAppliedPrice() == null
                    ? null : snapshot.previousAppliedPrice().toPlainString());
        }
        ledger.set("last-buy-rate-percent", buyPercent.toPlainString());
        ledger.set("last-sell-effective-percent", sellPercent.toPlainString());
        ledger.set("last-updated-utc", java.time.Instant.now().toString());
        ledgerStore.save(ledger);
        for (FileUpdate update : updates) atomicWrite(update.path(), update.content());
        return new ApplyResult(true, scanned, updates.size(), buys, sells, changed);
    }

    public boolean reloadEconomyShopGui() {
        // Changed: reload EconomyShopGUI after both buy and sell values have been updated on disk.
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

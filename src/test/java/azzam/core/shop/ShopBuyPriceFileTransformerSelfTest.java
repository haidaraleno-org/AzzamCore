package azzam.core.shop;


import java.math.BigDecimal;
import java.util.Map;

/** Regression checks for actual visible EconomyShopGUI buy-price YAML updates. */
public final class ShopBuyPriceFileTransformerSelfTest {
    private ShopBuyPriceFileTransformerSelfTest() {}
    public static void main(String[] args) throws Exception {
        String source = "# keep this comment\nitems:\n  stone:\n    buy: 100\n    sell: 40\n  disabled:\n    buy: 999999999\n    sell: -1\n";
        var first = ShopBuyPriceFileTransformer.apply("resources.yml", source, new BigDecimal("110"), Map.of());
        require(first.content().contains("buy: 110"), "110% must visibly change the shop's buy value");
        require(first.content().contains("sell: 40"), "the buy-only compatibility overload must leave sell values at 100%.");
        var dynamic = ShopBuyPriceFileTransformer.apply("resources.yml", source, new BigDecimal("110"), new BigDecimal("108.9"), Map.of());
        require(dynamic.content().contains("buy: 110"), "buy rate must scale buy values from their base.");
        require(dynamic.content().contains("sell: 43.56"), "sell values must scale independently from their base using the effective buy rate and sell variation.");
        var dynamicAgain = ShopBuyPriceFileTransformer.apply("resources.yml", dynamic.content(), new BigDecimal("90"), new BigDecimal("91.8"), dynamic.snapshots());
        require(dynamicAgain.content().contains("sell: 36.72"), "sell re-rates must use original base sell values without compounding.");
        require(first.content().contains("buy: 999999999"), "disabled buy sentinel must remain untouched");
        require(first.content().contains("# keep this comment"), "comments must be preserved");

        var second = ShopBuyPriceFileTransformer.apply("resources.yml", first.content(), new BigDecimal("50"), first.snapshots());
        require(second.content().contains("buy: 50"), "a second rate must calculate from the original base, not compound from 110%");

        String manuallyEdited = second.content().replace("buy: 50", "buy: 120");
        var third = ShopBuyPriceFileTransformer.apply("resources.yml", manuallyEdited, new BigDecimal("125"), second.snapshots());
        require(third.content().contains("buy: 150"), "a manual base-price edit must be adopted before applying the next rate");

        var zero = ShopBuyPriceFileTransformer.apply("resources.yml", source, BigDecimal.ZERO, Map.of());
        require(zero.content().contains("buy: 0"), "a zero-percent console override must result in zero buy cost");
        boolean overflowRejected = false;
        try { ShopBuyPriceFileTransformer.apply("resources.yml", source, new BigDecimal("1e309"), Map.of()); }
        catch (IllegalArgumentException expected) { overflowRejected = true; }
        require(overflowRejected, "a console rate that overflows EconomyShopGUI's numeric price range must be rejected before writing");
        if (args.length > 0) {
            // claim deployment coverage only when the test receives the real 22-file shop overlay. a toy fixture can pass while half the catalogue quietly escapes inspection.
            verifyAllShopFiles(java.nio.file.Path.of(args[0]));
            System.out.println("AzzamCore shop buy/sell transformer self-test passed (math and full 22-file overlay coverage).");
        }
        else {
            // the portable source build still exercises transformer behavior without claiming to inspect deployment YAML.
            System.out.println("AzzamCore shop buy/sell transformer math self-test passed (independent rates, non-compounding ledger, manual edits, sentinels, zero rate, overflow guard; no external overlay required).");
        }
    }
    private static void verifyAllShopFiles(java.nio.file.Path directory) throws Exception {
        java.util.List<java.nio.file.Path> files;
        try (var walk = java.nio.file.Files.walk(directory)) {
            files = walk.filter(java.nio.file.Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".yml"))
                    .sorted().toList();
        }
        require(files.size() == 22, "the full 22-file shop overlay must be present");
        java.util.Map<String, ShopBuyPriceFileTransformer.PriceSnapshot> snapshots = new java.util.LinkedHashMap<>();
        java.util.Map<java.nio.file.Path, String> original = new java.util.LinkedHashMap<>();
        for (var file : files) {
            String relative = directory.relativize(file).toString().replace('\\', '/');
            String content = java.nio.file.Files.readString(file);
            original.put(file, content);
            var baseline = ShopBuyPriceFileTransformer.apply(relative, content, new BigDecimal("100"), snapshots);
            snapshots = new java.util.LinkedHashMap<>(baseline.snapshots());
            require(baseline.content().equals(content), "100% must preserve every original shop price in " + relative);
        }
        int changedAt110 = 0;
        java.util.Map<java.nio.file.Path, String> adjusted110 = new java.util.LinkedHashMap<>();
        for (var file : files) {
            String relative = directory.relativize(file).toString().replace('\\', '/');
            var result = ShopBuyPriceFileTransformer.apply(relative, original.get(file), new BigDecimal("110"), new BigDecimal("109.45"), snapshots);
            snapshots = new java.util.LinkedHashMap<>(result.snapshots());
            adjusted110.put(file, result.content());
            changedAt110 += result.changedEntries();
        }
        require(changedAt110 > 1000, "110% must visibly change the majority of all configured buy prices");
        int changedAt50 = 0;
        for (var file : files) {
            String relative = directory.relativize(file).toString().replace('\\', '/');
            var result = ShopBuyPriceFileTransformer.apply(relative, adjusted110.get(file), new BigDecimal("50"), new BigDecimal("49.75"), snapshots);
            snapshots = new java.util.LinkedHashMap<>(result.snapshots());
            // allow files such as spawn_eggs.yml that contain only disabled buy sentinels; aggregate priced entries are asserted below.
            changedAt50 += result.changedEntries();
        }
        require(changedAt50 > 1000, "50% must change the majority of all configured buy prices");
    }
    private static void require(boolean condition, String message) { if (!condition) throw new IllegalStateException(message); }
}

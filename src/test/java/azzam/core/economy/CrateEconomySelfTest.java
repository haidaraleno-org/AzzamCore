package azzam.core.economy;

// the crate bridge must stay quiet unless the trusted dispatcher calls it; stray command access is not a feature.


import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.List;

/** verifies the configured CrazyCrates reward tables and their protected AzzamCore payout routes. */
public final class CrateEconomySelfTest {
    private CrateEconomySelfTest() {}

    public static void main(String[] args) {
        File directory = new File("../replacement-files/plugins/CrazyCrates/crates");
        YamlConfiguration economy = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        YamlConfiguration shop = YamlConfiguration.loadConfiguration(new File("../replacement-files/plugins/EconomyShopGUI/shops/resources.yml"));
        YamlConfiguration gemsShop = YamlConfiguration.loadConfiguration(new File("src/main/resources/gems-shop.yml"));
        long minimumRate = economy.getLong("exchange.minimum-idr-per-gem", 0L);
        if (minimumRate < 1L) throw new IllegalStateException("The minimum Rupiah-per-Gem rate must be configured for crate EV checks.");
        for (String crate : List.of("AzzamBasic", "AzzamRoyal", "AzzamMythic")) {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(new File(directory, crate + ".yml"));
            ConfigurationSection crateSection = yaml.getConfigurationSection("Crate");
            ConfigurationSection prizes = yaml.getConfigurationSection("Crate.Prizes");
            if (crateSection == null || prizes == null || crateSection.getInt("RequiredKeys", 0) != 1) {
                throw new IllegalStateException("Build 13 crate is missing its one-key configuration: " + crate);
            }
            double totalWeight = 0.0;
            double expectedValue = 0.0;
            boolean hasCash = false;
            boolean hasGems = false;
            for (String id : prizes.getKeys(false)) {
                ConfigurationSection prize = prizes.getConfigurationSection(id);
                if (prize == null) throw new IllegalStateException(crate + " prize " + id + " is malformed.");
                double probability = prize.getDouble("Weight", 0.0) / 100.0;
                if (probability <= 0.0) throw new IllegalStateException(crate + " has a non-positive prize weight: " + id);
                totalWeight += prize.getDouble("Weight", 0.0);
                double value = 0.0;
                for (String command : prize.getStringList("Commands")) {
                    if (command.startsWith("azzamcore eco-give ")) {
                        hasCash = true;
                        String[] tokens = command.split("\\s+");
                        value += Long.parseLong(tokens[tokens.length - 1]) * 0.85;
                    } else if (command.startsWith("azzamcore crate-gems ")) {
                        hasGems = true;
                        String[] tokens = command.split("\\s+");
                        value += Long.parseLong(tokens[tokens.length - 1]) * (double) minimumRate;
                    } else if (command.startsWith("give %player% ")) {
                        String[] tokens = command.split("\\s+");
                        String material = tokens[2].toLowerCase(java.util.Locale.ROOT);
                        int amount = Integer.parseInt(tokens[3]);
                        double unitSell = shop.getDouble("pages.page1.items." + material + ".sell", -1.0);
                        if (unitSell < 0.0) throw new IllegalStateException(crate + " item reward has no checked shop sell value: " + material);
                        value += unitSell * amount;
                    } else if (command.startsWith("eco give ") || command.startsWith("points give ")) {
                        throw new IllegalStateException(crate + " bypasses the controlled AzzamCore economy route.");
                    }
                }
                expectedValue += probability * value;
            }
            String keyId = switch (crate) { case "AzzamBasic" -> "basic-key"; case "AzzamRoyal" -> "royal-key"; default -> "mythic-key"; };
            int keyPrice = gemsShop.getInt("categories.crate-keys.products." + keyId + ".price-gems", 0);
            if (Math.abs(totalWeight - 100.0) > 0.000001 || !hasCash || !hasGems) {
                throw new IllegalStateException(crate + " must total 100 weight and include routed cash and Gems rewards; weight=" + totalWeight);
            }
            // the weighted base resale EV must stay below the cheapest configured Gem-denominated key cost.
            if (keyPrice < 1 || expectedValue >= keyPrice * (double) minimumRate) {
                throw new IllegalStateException(crate + " creates a positive expected-value loop at the minimum exchange rate: reward="
                        + expectedValue + ", keyCost=" + (keyPrice * minimumRate));
            }
        }
        // verify catalog items cannot be bought for fewer Gems than their configured shop resale value.
        ConfigurationSection categories = gemsShop.getConfigurationSection("categories");
        if (categories == null) throw new IllegalStateException("The Gems Store has no product categories.");
        int checkedItems = 0;
        for (String categoryId : categories.getKeys(false)) {
            ConfigurationSection products = gemsShop.getConfigurationSection("categories." + categoryId + ".products");
            if (products == null) continue;
            for (String productId : products.getKeys(false)) {
                String path = "categories." + categoryId + ".products." + productId;
                if (!"item".equalsIgnoreCase(gemsShop.getString(path + ".type", ""))) continue;
                String material = gemsShop.getString(path + ".material", "").toLowerCase(java.util.Locale.ROOT);
                int amount = gemsShop.getInt(path + ".amount", 0);
                int price = gemsShop.getInt(path + ".price-gems", 0);
                if (material.isBlank() || amount < 1 || amount > 64 || price < 1) {
                    throw new IllegalStateException("Malformed Gems Store item: " + path);
                }
                double sellValue = findSellValue(shop, material);
                if (sellValue > 0.0 && price * (double) minimumRate <= sellValue * amount) {
                    throw new IllegalStateException("Gems Store item can be resold above its purchase cost: " + path);
                }
                checkedItems++;
            }
        }
        if (checkedItems < 3) throw new IllegalStateException("Expected all three configured special-item products to be checked.");
        System.out.println("Build 13 crate economy checks passed (100% weights, routed payouts, expected reward EV, and item resale checks). ");
    }

    private static double findSellValue(YamlConfiguration shop, String material) {
        ConfigurationSection pages = shop.getConfigurationSection("pages");
        if (pages == null) return -1.0;
        for (String page : pages.getKeys(false)) {
            double value = shop.getDouble("pages." + page + ".items." + material + ".sell", -1.0);
            if (value >= 0.0) return value;
        }
        return -1.0;
    }
}

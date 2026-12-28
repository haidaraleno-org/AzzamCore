package id.azzam.server.core.voucher;

import org.bukkit.configuration.file.YamlConfiguration;
import java.io.File;
import java.util.List;

/** Build 13 verifies the new voucher reward catalog is allowlisted and contains no command payloads. */
public final class VoucherRewardCatalogSelfTest {
    private VoucherRewardCatalogSelfTest() {}

    public static void main(String[] args) {
        YamlConfiguration config = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        for (String id : List.of("basic", "royal", "mythic")) {
            String crate = config.getString("vouchers.crate-keys." + id + ".crate-id", "");
            if (!crate.matches("Azzam(Basic|Royal|Mythic)")) throw new IllegalStateException("Missing configured crate-key ID: " + id);
        }
        for (String id : List.of("starter-supplies", "builder-pack")) {
            String path = "vouchers.reward-items." + id;
            if (config.getString(path + ".material", "").isBlank()
                    || config.getInt(path + ".amount", 0) < 1
                    || config.getConfigurationSection(path) == null
                    || config.getConfigurationSection(path).contains("command")) {
                throw new IllegalStateException("Reward voucher definition is incomplete or contains a command: " + id);
            }
        }
        YamlConfiguration store = YamlConfiguration.loadConfiguration(new File("src/main/resources/gems-shop.yml"));
        int gemsVoucherPrice = store.getInt("categories.custom-vouchers.products.gems-5.price-gems", 0);
        if (gemsVoucherPrice <= 5) {
            throw new IllegalStateException("A 5-Gem voucher must cost more than its face value to prevent a purchase/redemption loop.");
        }
        System.out.println("Build 13 voucher catalog checks passed (configured crate IDs, safe item-only rewards, and no discounted Gems-voucher loop).");
    }
}

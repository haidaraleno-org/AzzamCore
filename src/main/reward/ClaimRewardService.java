package azzam.core.reward;


import azzam.core.economy.VaultBridge;
import azzam.core.storage.AtomicYamlStore;
import azzam.core.util.RupiahFormatter;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** UTC daily and ISO-weekly cash/item rewards with a persisted claim ledger. */
public final class ClaimRewardService {
    public record Result(boolean success, String message) {}

    private final JavaPlugin plugin;
    private final VaultBridge economy;
    private final AtomicYamlStore store;
    private final YamlConfiguration ledger;

    public ClaimRewardService(JavaPlugin plugin, VaultBridge economy, AtomicYamlStore store) throws IOException {
        this.plugin = plugin;
        this.economy = economy;
        this.store = store;
        this.ledger = store.load();
        // incomplete reward intents are never silently paid twice after a crash. recovery prefers an unpaid marker over a duplicate payout; explaining why a crash minted free Gems would be a miserable fucking support ticket.
        for (String uuid : ledger.getKeys(false)) {
            if (ledger.getString(uuid + ".daily.status", "").equals("STARTED")
                    || ledger.getString(uuid + ".weekly.status", "").equals("STARTED")) {
                plugin.getLogger().warning("Reward claim for " + uuid + " was interrupted; inspect rewards.yml before manual resolution.");
            }
        }
    }

    public synchronized Result claim(Player player, boolean weekly) {
        String kind = weekly ? "weekly" : "daily";
        String period = currentPeriod(weekly);
        String base = player.getUniqueId() + "." + kind + ".";
        String previous = ledger.getString(base + "period", "");
        String previousStatus = ledger.getString(base + "status", "");
        if (period.equals(previous) && !previousStatus.equals("FAILED")) {
            // an interrupted STARTED claim is never auto-retried (it may have deposited already); completed claims stay one-per-period.
            String message = previousStatus.equals("STARTED")
                    ? "Your previous " + kind + " claim needs staff review before it can be retried."
                    : "You have already claimed your " + kind + " reward for this UTC period.";
            return new Result(false, message);
        }
        // resolve the highest inherited premium rank so rewards scale with rank without stacking every parent bonus.
        String rewardRank = rewardRank(player);
        String rewardPath = rewardRank.isEmpty() ? "rewards." : "rewards.rank-bonuses." + rewardRank + ".";
        long fallbackMoney = weekly ? plugin.getConfig().getLong("rewards.weekly-money", 6000L)
                : plugin.getConfig().getLong("rewards.daily-money", 1200L);
        long money = plugin.getConfig().getLong(rewardPath + (weekly ? "weekly-money" : "daily-money"), fallbackMoney);
        if (money < 0 || money > VaultBridge.MAX_EXACT_INTEGER_AMOUNT) {
            return new Result(false, "The reward is not configured safely. Contact staff.");
        }
        try {
            // write the claim intent before the economy deposit to make crash recovery detectable and prevent duplicate claims.
            ledger.set(base + "period", period);
            ledger.set(base + "status", "STARTED");
            ledger.set(base + "started-at-utc", Instant.now().toString());
            ledger.set(base + "money", money);
            // persist the selected reward tier with the claim for clear transaction/support history.
            ledger.set(base + "rank", rewardRank.isEmpty() ? "default" : rewardRank);
            store.save(ledger);

            if (money > 0 && !economy.deposit(player, money)) {
                ledger.set(base + "status", "FAILED");
                ledger.set(base + "failed-at-utc", Instant.now().toString());
                store.save(ledger);
                return new Result(false, "Your reward could not be deposited. No items were granted; please contact staff.");
            }

            List<ItemStack> items = weekly
                    ? List.of(new ItemStack(Material.COOKED_BEEF, 24), new ItemStack(Material.IRON_INGOT, 8),
                        new ItemStack(Material.GOLDEN_CARROT, 8), new ItemStack(Material.TORCH, 16))
                    : List.of(new ItemStack(Material.BREAD, 8), new ItemStack(Material.TORCH, 8));
            for (ItemStack item : items) {
                Map<Integer, ItemStack> overflow = player.getInventory().addItem(item);
                overflow.values().forEach(leftover -> player.getWorld().dropItemNaturally(player.getLocation(), leftover));
            }
            ledger.set(base + "status", "COMPLETE");
            ledger.set(base + "completed-at-utc", Instant.now().toString());
            ledger.set(base + "items", items.stream().map(item -> item.getType().name() + " x" + item.getAmount()).toList());
            store.save(ledger);
            return new Result(true, (weekly ? "Weekly" : "Daily") + " reward claimed"
                    + (rewardRank.isEmpty() ? "" : " (" + rewardRank.toUpperCase(java.util.Locale.ROOT) + " bonus)")
                    + ": " + RupiahFormatter.format(money) + " and supplies. Next claim period: " + nextPeriod(weekly) + " UTC.");
        } catch (ReflectiveOperationException | IOException error) {
            plugin.getLogger().severe("Could not complete " + kind + " reward for " + player.getUniqueId() + ": " + error.getMessage());
            return new Result(false, "The reward could not be confirmed. Please contact staff before retrying.");
        }
    }

    // highest tier wins; checking from MYTHIC down avoids adding inherited reward bonuses together.
    private static String rewardRank(Player player) {
        for (String rank : List.of("mythic", "elite", "mvpplus", "mvp", "vipplus", "vip")) {
            if (player.hasPermission("commandwhitelist.group." + rank)) return rank;
        }
        return "";
    }

    public synchronized String status(Player player, boolean weekly) {
        String kind = weekly ? "weekly" : "daily";
        String base = player.getUniqueId() + "." + kind + ".";
        String current = currentPeriod(weekly);
        String claimed = ledger.getString(base + "period", "");
        return current.equals(claimed) ? "Claimed for this UTC " + kind + " period."
                : "Available now. Current period: " + current + " UTC.";
    }

    public static String currentPeriod(boolean weekly) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        if (!weekly) return today.toString();
        WeekFields iso = WeekFields.ISO;
        return String.format(java.util.Locale.ROOT, "%04d-W%02d", today.get(iso.weekBasedYear()), today.get(iso.weekOfWeekBasedYear()));
    }

    private static String nextPeriod(boolean weekly) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        return (weekly ? today.with(java.time.DayOfWeek.MONDAY).plusWeeks(1) : today.plusDays(1)).toString();
    }
}

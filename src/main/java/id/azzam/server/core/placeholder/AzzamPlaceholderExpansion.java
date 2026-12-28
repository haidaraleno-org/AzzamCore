package id.azzam.server.core.placeholder;

import id.azzam.server.core.bank.BankService;
import id.azzam.server.core.economy.VaultBridge;
import id.azzam.server.core.util.RupiahFormatter;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.bukkit.plugin.java.JavaPlugin;

/** PlaceholderAPI bridge for the separate cash/debt and opened-bank balances shown by TAB. */
public final class AzzamPlaceholderExpansion extends PlaceholderExpansion {
    private final JavaPlugin plugin;
    private final BankService bank;
    private final VaultBridge economy;

    public AzzamPlaceholderExpansion(JavaPlugin plugin, BankService bank, VaultBridge economy) {
        this.plugin = plugin;
        this.bank = bank;
        this.economy = economy;
    }

    @Override public @NotNull String getIdentifier() { return "azzamcore"; }
    @Override public @NotNull String getAuthor() { return "Haidar Aleno"; }
    @Override public @NotNull String getVersion() { return plugin.getPluginMeta().getVersion(); }
    @Override public boolean persist() { return true; }

    @Override
    public @Nullable String onRequest(OfflinePlayer player, @NotNull String params) {
        if (player == null || player.getUniqueId() == null) return "0";
        try {
            return switch (params.toLowerCase(java.util.Locale.ROOT)) {
                case "bank_balance" -> String.format(java.util.Locale.US, "%.2f", bank.balance(player.getUniqueId()));
                case "bank_balance_formatted" -> bank.hasAccount(player.getUniqueId())
                        ? RupiahFormatter.format((long) bank.balance(player.getUniqueId())) : RupiahFormatter.format(0L);
                // Changed: TAB uses this combined placeholder to show red [N/A] before opening and green savings afterwards.
                case "bank_scoreboard" -> bank.hasAccount(player.getUniqueId())
                        ? "&a" + RupiahFormatter.format((long) bank.balance(player.getUniqueId())) : "&c[N/A]";
                case "cash_balance" -> String.format(java.util.Locale.US, "%.2f", economy.balance(player));
                case "cash_balance_formatted", "cash_display_formatted" -> {
                    long debt = (long) bank.debtBalance(player.getUniqueId());
                    if (debt > 0L) yield "-" + RupiahFormatter.format(debt);
                    yield RupiahFormatter.format((long) economy.balance(player));
                }
                case "cash_debt_formatted" -> RupiahFormatter.format((long) bank.debtBalance(player.getUniqueId()));
                case "bank_account" -> bank.hasAccount(player.getUniqueId()) ? "true" : "false";
                default -> null;
            };
        } catch (ReflectiveOperationException | RuntimeException error) {
            plugin.getLogger().warning("Placeholder request failed for " + player.getUniqueId() + ": " + error.getMessage());
            return "0";
        }
    }
}

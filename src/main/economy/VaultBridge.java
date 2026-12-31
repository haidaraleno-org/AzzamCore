package azzam.core.economy;


import azzam.core.bank.BankService;
import azzam.core.bank.VaultCashRouter;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Method;

/**
 * uses the Vault Economy service without bundling or replacing the installed Vault-compatible bridge.
 * the VaultUnlocked distribution registers under Bukkit's plugin name "Vault"; the configured Rupiah provider remains unchanged.
 */
public final class VaultBridge {
    // retain the public compatibility constant while sharing its value with the bank ledger.
    public static final long MAX_EXACT_INTEGER_AMOUNT = MoneyLimits.MAX_EXACT_INTEGER_AMOUNT;
    private final Object provider;
    private final Class<?> economyType;
    private final Class<?> responseType;

    private VaultBridge(Object provider, Class<?> economyType, Class<?> responseType) {
        this.provider = provider;
        this.economyType = economyType;
        this.responseType = responseType;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static VaultBridge connect() throws ReflectiveOperationException {
        // look up the real Bukkit plugin identifier; the VaultUnlocked 2.21.1 JAR registers as "Vault". the JAR filename is not the Bukkit identity; the plugin manager only recognizes the registered name, not our assumptions;
        Plugin vaultPlugin = Bukkit.getPluginManager().getPlugin("Vault");
        if (vaultPlugin == null || !vaultPlugin.isEnabled()) {
            throw new IllegalStateException("Vault is required. Install the VaultUnlocked 2.21.1 build that registers its Bukkit plugin name as 'Vault'.");
        }
        String vaultVersion = vaultPlugin.getDescription().getVersion();
        if (!"2.21.1".equals(vaultVersion)) {
            throw new IllegalStateException("AzzamCore requires Vault 2.21.1 (VaultUnlocked distribution); found " + vaultVersion + ".");
        }
        Class<?> economyType = Class.forName("net.milkbowl.vault.economy.Economy");
        Class<?> responseType = Class.forName("net.milkbowl.vault.economy.EconomyResponse");
        RegisteredServiceProvider registration = Bukkit.getServicesManager().getRegistration((Class) economyType);
        if (registration == null || registration.getProvider() == null) {
            throw new IllegalStateException("No Vault Economy provider is registered.");
        }
        return new VaultBridge(registration.getProvider(), economyType, responseType);
    }

    // install the cash-cap/bank router as the highest Vault Economy service so Jobs/Essentials deposits share one enforced balance policy.
    public VaultBridge installCashBankRouting(JavaPlugin plugin, BankService bank, long cashCap, double incomeMultiplier) {
        Object routed = VaultCashRouter.register(plugin, provider, economyType, responseType, bank, cashCap, incomeMultiplier);
        return new VaultBridge(routed, economyType, responseType);
    }

    // /paycash marks only its own recipient deposit as player-originated; overflow must be denied rather than banked. a cash cap is not permission to eat the remainder; that would be bullshit.
    public boolean depositPlayerTransfer(OfflinePlayer player, long amount) throws ReflectiveOperationException {
        if (provider == null || amount < 1L || amount > MAX_EXACT_INTEGER_AMOUNT) return false;
        try {
            return VaultCashRouter.asPlayerTransfer(() -> deposit(player, amount));
        } catch (ReflectiveOperationException error) {
            throw error;
        } catch (Exception error) {
            throw new ReflectiveOperationException("Could not process the cash transfer.", error);
        }
    }

    public double balance(OfflinePlayer player) throws ReflectiveOperationException {
        Method method = economyType.getMethod("getBalance", OfflinePlayer.class);
        Object value = method.invoke(provider, player);
        return ((Number) value).doubleValue();
    }

    public boolean withdraw(OfflinePlayer player, long amount) throws ReflectiveOperationException {
        if (amount < 1L || amount > MAX_EXACT_INTEGER_AMOUNT) return false;
        Method method = economyType.getMethod("withdrawPlayer", OfflinePlayer.class, double.class);
        Object response = method.invoke(provider, player, (double) amount);
        return transactionSucceeded(response);
    }

    public boolean deposit(OfflinePlayer player, long amount) throws ReflectiveOperationException {
        if (amount < 1L || amount > MAX_EXACT_INTEGER_AMOUNT) return false;
        Method method = economyType.getMethod("depositPlayer", OfflinePlayer.class, double.class);
        Object response = method.invoke(provider, player, (double) amount);
        return transactionSucceeded(response);
    }

    // return previously owned cash without applying the server-income reduction during bank withdrawals or transaction refunds.
    public boolean depositBankWithdrawal(OfflinePlayer player, long amount) throws ReflectiveOperationException {
        if (amount < 1L || amount > MAX_EXACT_INTEGER_AMOUNT) return false;
        try {
            return VaultCashRouter.asNonIncomeDeposit(() -> deposit(player, amount));
        } catch (ReflectiveOperationException error) {
            throw error;
        } catch (Exception error) {
            throw new ReflectiveOperationException("Could not return the existing cash balance.", error);
        }
    }

    private boolean transactionSucceeded(Object response) throws ReflectiveOperationException {
        Method success = responseType.getMethod("transactionSuccess");
        return Boolean.TRUE.equals(success.invoke(response));
    }
}

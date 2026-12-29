package id.azzam.server.core.bank;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import id.azzam.server.core.tax.TaxMath;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.util.concurrent.Callable;

/**
 * Wraps the active Vault Economy service. Server deposits fill cash to the configured cap and route
 * overflow to the bank. The /paycash path uses a strict transfer context and never banks overflow.
 */
public final class VaultCashRouter implements InvocationHandler {
    private static final ThreadLocal<Boolean> PLAYER_TRANSFER = ThreadLocal.withInitial(() -> false);
    // Changed: bank withdrawals/refunds bypass the income multiplier because they move existing money rather than create income.
    private static final ThreadLocal<Boolean> NON_INCOME_DEPOSIT = ThreadLocal.withInitial(() -> false);
    private final JavaPlugin plugin;
    private final Object delegate;
    private final BankService bank;
    private final long cashCap;
    private final double incomeMultiplier;
    private final Class<?> economyType;
    private final Class<?> responseType;

    private VaultCashRouter(JavaPlugin plugin, Object delegate, BankService bank, long cashCap, double incomeMultiplier, Class<?> economyType, Class<?> responseType) {
        this.plugin = plugin;
        this.delegate = delegate;
        this.bank = bank;
        this.cashCap = cashCap;
        this.incomeMultiplier = incomeMultiplier;
        this.economyType = economyType;
        this.responseType = responseType;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static Object register(JavaPlugin plugin, Object delegate, Class<?> economyType,
                                  Class<?> responseType, BankService bank, long cashCap, double incomeMultiplier) {
        VaultCashRouter handler = new VaultCashRouter(plugin, delegate, bank, cashCap, incomeMultiplier, economyType, responseType);
        Object proxy = Proxy.newProxyInstance(economyType.getClassLoader(), new Class<?>[]{economyType}, handler);
        // Changed: register at the highest service priority so Jobs, Essentials and other Vault consumers use cash/bank routing.
        Bukkit.getServicesManager().register((Class) economyType, proxy, plugin, ServicePriority.Highest);
        return proxy;
    }

    public static <T> T asPlayerTransfer(Callable<T> operation) throws Exception {
        boolean previous = PLAYER_TRANSFER.get();
        PLAYER_TRANSFER.set(true);
        try { return operation.call(); }
        finally { PLAYER_TRANSFER.set(previous); }
    }

    /** Changed: perform a balance movement (bank withdrawal or refund) without applying the income nerf. */
    public static <T> T asNonIncomeDeposit(Callable<T> operation) throws Exception {
        boolean previous = NON_INCOME_DEPOSIT.get();
        NON_INCOME_DEPOSIT.set(true);
        try { return operation.call(); }
        finally { NON_INCOME_DEPOSIT.set(previous); }
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if (method.getDeclaringClass() == Object.class) {
            return switch (method.getName()) {
                case "toString" -> "AzzamCore Cash/Bank Vault Economy Router";
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                default -> method.invoke(delegate, args);
            };
        }
        if (!method.getName().equals("depositPlayer") || args == null) return invokeDelegate(method, args);

        OfflinePlayer target = null;
        int amountIndex = -1;
        for (int i = 0; i < args.length; i++) {
            if (args[i] instanceof OfflinePlayer offline) target = offline;
            // Changed: only the first legacy String argument is a player name; a later String may be a world name.
            else if (i == 0 && args[i] instanceof String name) target = Bukkit.getOfflinePlayer(name);
            if (args[i] instanceof Number && i == args.length - 1) amountIndex = i;
        }
        if (target == null || amountIndex < 0) return invokeDelegate(method, args);
        double amount = ((Number) args[amountIndex]).doubleValue();
        if (!Double.isFinite(amount) || amount <= 0) return invokeDelegate(method, args);

        double currentCash = balance(target);
        if (PLAYER_TRANSFER.get() || NON_INCOME_DEPOSIT.get()) {
            // Changed: player payments and bank movements stay exact; they cannot be discounted or overflow into bank.
            if (!CashBankMath.playerTransferFits(currentCash, amount, cashCap)) {
                return response(0.0, currentCash, false, "Recipient cash balance would exceed the cash limit.");
            }
            return invokeDelegate(method, args);
        }

        // Changed: every ordinary Vault income deposit first passes through the existing global income multiplier.
        boolean incomeTaxEnabled = plugin.getConfig().getBoolean("taxes.vault-income.enabled", true);
        double configuredTaxRate = plugin.getConfig().getDouble("taxes.vault-income.rate-percent", 5.0);
        BigDecimal taxRate = BigDecimal.valueOf(TaxMath.clampConfiguredPercent(configuredTaxRate, 5.0));
        // Changed: retain the established CashBankMath route explicitly so rank-benefit invariants and all Vault income callers use the same 85% adjustment.
        double incomeAfterServerAdjustment = CashBankMath.applyIncomeMultiplier(amount, incomeMultiplier);
        BigDecimal grossAmount = TaxMath.normalize(BigDecimal.valueOf(amount));
        BigDecimal adjustedAmount = TaxMath.normalize(BigDecimal.valueOf(incomeAfterServerAdjustment));
        BigDecimal serverAdjustmentAmount = TaxMath.normalize(grossAmount.subtract(adjustedAmount).max(BigDecimal.ZERO));
        // Changed: apply only the optional fixed withholding after the pre-existing global income reduction.
        TaxMath.Breakdown withholding = TaxMath.withhold(adjustedAmount,
                incomeTaxEnabled ? taxRate : BigDecimal.ZERO);
        TaxMath.IncomeBreakdown income = new TaxMath.IncomeBreakdown(grossAmount, adjustedAmount,
                serverAdjustmentAmount, withholding.taxAmount(), withholding.finalAmount());
        double creditedAmount = income.netAmount().doubleValue();
        if (creditedAmount < 0.01) {
            // Changed: a configured 100% withholding is a successful fully-withheld payout, not a Vault transaction failure.
            if (incomeTaxEnabled && income.taxAmount().compareTo(income.adjustedAmount()) >= 0
                    && income.adjustedAmount().signum() > 0) {
                sendIncomeReceipt(target, income, taxRate, incomeTaxEnabled, 0.0);
                return response(0.0, currentCash, true, "Income was fully withheld by the configured tax rate.");
            }
            return response(0.0, currentCash, false, "The income adjustment produced no payable amount.");
        }
        // Changed: pay existing combat-log debt from the net amount, so neither tax nor the cash/bank split can be bypassed.
        double availableAmount = bank.settleDebt(target.getUniqueId(), creditedAmount);
        if (availableAmount < 0.0) return response(0.0, currentCash, false, "Outstanding cash debt could not be settled safely.");
        double debtPaid = creditedAmount - availableAmount;
        CashBankMath.Split split = CashBankMath.split(currentCash, availableAmount, cashCap);
        double cashPart = split.cash();
        double bankPart = split.bank();
        if (bankPart > 0 && !bank.depositOverflow(target.getUniqueId(), bankPart)) {
            if (debtPaid > 0) bank.addDebt(target.getUniqueId(), debtPaid); // Changed: roll debt settlement back if pending/account overflow cannot be persisted.
            return response(0.0, currentCash, false, "Bank overflow deposit could not be saved.");
        }
        if (cashPart <= 0.000001) {
            // Changed: still show the gross-first receipt when the net payout is entirely banked or settles debt.
            sendIncomeReceipt(target, income, taxRate, incomeTaxEnabled, bankPart);
            return response(creditedAmount, currentCash, true,
                    debtPaid > 0 ? "Income applied to outstanding cash debt; remaining overflow was preserved in bank." : "Cash-cap overflow was preserved in bank.");
        }

        Object[] adjusted = args.clone();
        adjusted[amountIndex] = cashPart;
        Object cashResponse = method.invoke(delegate, adjusted);
        if (!transactionSuccess(cashResponse)) {
            if (bankPart > 0 && !bank.refundOverflow(target.getUniqueId(), bankPart)) {
                // Changed: rollback the exact account or pending-overflow bucket if Vault rejects the cash portion.
                pluginLog("Bank overflow rollback requires reconciliation for " + target.getUniqueId());
            }
            if (debtPaid > 0) bank.addDebt(target.getUniqueId(), debtPaid);
            return cashResponse;
        }
        double newBalance = currentCash + cashPart;
        // Changed: show the gross amount before the existing server adjustment and PPh withholding after a successful credit.
        sendIncomeReceipt(target, income, taxRate, incomeTaxEnabled, bankPart);
        return response(creditedAmount, newBalance, true, debtPaid > 0
                ? "Income adjusted; outstanding cash debt was paid before the remaining balance was credited."
                : bankPart > 0 ? "Income adjusted; cash-cap overflow preserved in bank." : "Income adjustment applied.");
    }

    // Changed: send an itemized gross-first income receipt so players can see the base Jobs/reward payout before deductions.
    private void sendIncomeReceipt(OfflinePlayer target, TaxMath.IncomeBreakdown income, BigDecimal taxRate,
                                   boolean taxEnabled, double bankOverflow) {
        if (!plugin.getConfig().getBoolean("taxes.vault-income.notify-player", true)) return;
        org.bukkit.entity.Player player = Bukkit.getPlayer(target.getUniqueId());
        if (player == null) return;

        StringBuilder message = new StringBuilder("§f[§eAzzamTax§f] §7Gross income: §f")
                .append(TaxMath.formatRupiah(income.grossAmount()));
        if (income.serverAdjustmentAmount().signum() > 0) {
            message.append("\n§7Server income adjustment: §c-")
                    .append(TaxMath.formatRupiah(income.serverAdjustmentAmount()));
        }
        if (taxEnabled) {
            message.append("\n§7PPh withholding (").append(TaxMath.formatPercent(taxRate)).append("%): §c-")
                    .append(TaxMath.formatRupiah(income.taxAmount()));
        }
        message.append("\n§7Net payout: §a").append(TaxMath.formatRupiah(income.netAmount()));
        if (bankOverflow > 0.000001) {
            message.append("\n§7Cash-cap overflow sent to bank: §e")
                    .append(TaxMath.formatRupiah(BigDecimal.valueOf(bankOverflow)));
        }
        player.sendMessage(message.toString());
    }

    private Object invokeDelegate(Method method, Object[] args) throws Throwable {
        try { return method.invoke(delegate, args); }
        catch (java.lang.reflect.InvocationTargetException error) { throw error.getCause(); }
    }

    private double balance(OfflinePlayer player) throws ReflectiveOperationException {
        Method method = economyType.getMethod("getBalance", OfflinePlayer.class);
        return ((Number) method.invoke(delegate, player)).doubleValue();
    }

    private boolean transactionSuccess(Object response) throws ReflectiveOperationException {
        return Boolean.TRUE.equals(responseType.getMethod("transactionSuccess").invoke(response));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Object response(double amount, double balance, boolean success, String message) throws ReflectiveOperationException {
        Class<?> responseEnum = Class.forName(responseType.getName() + "$ResponseType");
        Object type = Enum.valueOf((Class<? extends Enum>) responseEnum, success ? "SUCCESS" : "FAILURE");
        Constructor<?> constructor = responseType.getConstructor(double.class, double.class, responseEnum, String.class);
        return constructor.newInstance(amount, balance, type, message);
    }

    private void pluginLog(String message) {
        Bukkit.getLogger().severe("[AzzamCore] " + message);
    }
}

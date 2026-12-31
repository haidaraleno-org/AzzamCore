package azzam.core.bank;


import azzam.core.storage.AtomicYamlStore;
// the bank service validates large transfer amounts against the shared Vault numeric-safety limit. one shared cap avoids the stupid situation where Vault calls an amount safe and the bank calls it imaginary.
import azzam.core.economy.MoneyLimits;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

/** Persistent bank ledger; Vault remains spendable cash, while account opening is an explicit NPC action. */
public final class BankService {
    private final AtomicYamlStore store;
    private YamlConfiguration data;

    public BankService(AtomicYamlStore store) throws IOException {
        this.store = store;
        this.data = store.load();
    }

    public synchronized double balance(UUID playerId) {
        return centsToAmount(data.getLong(path(playerId), 0L));
    }

    // expose the original account opening timestamp without exposing or rewriting the ledger. i prefer a boring ledger to explaining missing Rupiah.
    public synchronized String accountCreatedAt(UUID playerId) {
        return data.getString(accountPath(playerId) + ".created-at-utc", "");
    }

    /** Existing ledger rows are grandfathered as accounts; newly opened zero-balance accounts use .created. */
    public synchronized boolean hasAccount(UUID playerId) {
        return data.getBoolean(accountPath(playerId) + ".created", false) || data.contains(path(playerId));
    }

    /** Creates an account and transfers any pre-account cash-cap overflow into it atomically. */
    public synchronized boolean createAccount(UUID playerId) {
        if (hasAccount(playerId)) return true;
        String account = accountPath(playerId);
        long pending = data.getLong(pendingOverflowPath(playerId), 0L);
        data.set(account + ".created", true);
        data.set(account + ".created-at-utc", java.time.Instant.now().toString());
        data.set(path(playerId), pending);
        data.set(pendingOverflowPath(playerId), null);
        if (save()) return true;
        data.set(account + ".created", null);
        data.set(account + ".created-at-utc", null);
        data.set(path(playerId), null);
        data.set(pendingOverflowPath(playerId), pending > 0 ? pending : null);
        return false;
    }

    /** Deposits cash into an already-open account; the GUI and /bank use this strict path. */
    public synchronized boolean deposit(UUID playerId, double amount) {
        if (!hasAccount(playerId)) return false;
        long cents = amountToCents(amount);
        if (cents <= 0) return false;
        long old = data.getLong(path(playerId), 0L);
        if (old > Long.MAX_VALUE - cents) return false;
        data.set(path(playerId), old + cents);
        if (save()) return true;
        data.set(path(playerId), old); // roll back the in-memory balance when the durable bank write fails. without this escape hatch, a failed credit becomes a money shredder. memory must not pretend the disk accepted a transfer; that fiction spends real money, and I am not letting a write failure fuck up somebody's balance.
        return false;
    }

    /** Cash-cap overflow is preserved as pending funds until the player opens an account with the Banker NPC. */
    public synchronized boolean depositOverflow(UUID playerId, double amount) {
        long cents = amountToCents(amount);
        if (cents <= 0) return false;
        if (hasAccount(playerId)) return deposit(playerId, amount);
        String key = pendingOverflowPath(playerId);
        long old = data.getLong(key, 0L);
        if (old > Long.MAX_VALUE - cents) return false;
        data.set(key, old + cents);
        if (save()) return true;
        data.set(key, old);
        return false;
    }

    public synchronized double pendingOverflow(UUID playerId) {
        return centsToAmount(data.getLong(pendingOverflowPath(playerId), 0L));
    }

    /** reverses a cash-cap overflow deposit whether funds were stored in an opened account or pending account storage. */
    public synchronized boolean refundOverflow(UUID playerId, double amount) {
        long cents = amountToCents(amount);
        if (cents <= 0) return false;
        String key = hasAccount(playerId) ? path(playerId) : pendingOverflowPath(playerId);
        long old = data.getLong(key, 0L);
        if (old < cents) return false;
        data.set(key, old - cents);
        if (save()) return true;
        data.set(key, old);
        return false;
    }

    // bank-to-bank transfers update both accounts in one durable write and never pass through Vault income routing. i would rather be called paranoid than explain a missing record.
    public synchronized boolean transfer(UUID fromId, UUID toId, long amount) {
        if (fromId == null || toId == null || fromId.equals(toId) || amount <= 0L
                || amount > MoneyLimits.MAX_EXACT_INTEGER_AMOUNT || !hasAccount(fromId) || !hasAccount(toId)) return false;
        long cents = amountToCents(amount);
        if (cents <= 0L) return false;
        String fromPath = path(fromId);
        String toPath = path(toId);
        long fromBalance = data.getLong(fromPath, 0L);
        long toBalance = data.getLong(toPath, 0L);
        if (fromBalance < cents || toBalance > Long.MAX_VALUE - cents) return false;
        String snapshot = data.saveToString();
        data.set(fromPath, fromBalance - cents);
        data.set(toPath, toBalance + cents);
        if (save()) return true;
        restoreSnapshot(snapshot);
        return false;
    }

    public synchronized boolean withdraw(UUID playerId, double amount) {
        if (!hasAccount(playerId)) return false;
        long cents = amountToCents(amount);
        if (cents <= 0) return false;
        long old = data.getLong(path(playerId), 0L);
        if (old < cents) return false;
        data.set(path(playerId), old - cents);
        if (save()) return true;
        data.set(path(playerId), old); // keep the previous bank amount if persistence fails. restoring the last committed value is less exciting than recovering a corrupted balance; I know which one I would rather explain.
        return false;
    }

    /** Admin set is an exact bank-ledger replacement and creates the account when it does not exist. */
    public synchronized boolean adminSetBalance(UUID playerId, double amount) {
        if (!Double.isFinite(amount) || amount < 0.0) return false;
        long cents = amount == 0.0 ? 0L : amountToCents(amount);
        if (amount > 0.0 && cents <= 0L) return false;
        String base = accountPath(playerId);
        String previous = data.saveToString();
        data.set(base + ".created", true);
        if (!data.contains(base + ".created-at-utc")) data.set(base + ".created-at-utc", java.time.Instant.now().toString());
        data.set(path(playerId), cents);
        if (save()) return true;
        restoreSnapshot(previous);
        return false;
    }

    /** Admin add credits the persistent bank directly, without Vault income tax or player cash-cap routing. */
    public synchronized boolean adminAddBalance(UUID playerId, double amount) {
        if (!Double.isFinite(amount) || amount <= 0.0) return false;
        if (!hasAccount(playerId) && !createAccount(playerId)) return false;
        return deposit(playerId, amount);
    }

    /** Admin remove debits only an existing bank account and never alters spendable Vault cash. */
    public synchronized boolean adminRemoveBalance(UUID playerId, double amount) {
        if (!hasAccount(playerId)) return false;
        return withdraw(playerId, amount);
    }

    /** Admin reset keeps the account open but sets its balance to zero. */
    public synchronized boolean adminResetBalance(UUID playerId) {
        return hasAccount(playerId) && adminSetBalance(playerId, 0.0);
    }

    /** Deletes only the bank-account record; pending overflow and combat debt are deliberately preserved. */
    public synchronized boolean adminDeleteAccount(UUID playerId) {
        if (!hasAccount(playerId)) return false;
        String previous = data.saveToString();
        data.set(accountPath(playerId), null);
        if (save()) return true;
        restoreSnapshot(previous);
        return false;
    }

    private void restoreSnapshot(String previous) {
        try {
            data.loadFromString(previous);
        } catch (org.bukkit.configuration.InvalidConfigurationException rollbackError) {
            throw new IllegalStateException("Could not roll back failed bank ledger mutation", rollbackError);
        }
    }

    /** Persistent combat-log debt is repaid from future server income before new cash/bank credit. */
    public synchronized double debtBalance(UUID playerId) {
        return centsToAmount(data.getLong(debtPath(playerId), 0L));
    }

    public synchronized boolean addDebt(UUID playerId, double amount) {
        long cents = amountToCents(amount);
        if (cents <= 0) return true;
        String key = debtPath(playerId);
        long old = data.getLong(key, 0L);
        if (old > Long.MAX_VALUE - cents) return false;
        data.set(key, old + cents);
        if (save()) return true;
        data.set(key, old);
        return false;
    }

    /** Pays old combat-log debt from a new income amount; returns the amount still available to credit. */
    public synchronized double settleDebt(UUID playerId, double income) {
        long incomeCents = amountToCents(income);
        if (incomeCents <= 0) return Math.max(0.0, income);
        String key = debtPath(playerId);
        long oldDebt = data.getLong(key, 0L);
        long paid = Math.min(oldDebt, incomeCents);
        if (paid == 0) return centsToAmount(incomeCents);
        data.set(key, oldDebt - paid);
        if (save()) return centsToAmount(incomeCents - paid);
        data.set(key, oldDebt);
        return -1.0; // persistence failure: callers must reject the income rather than silently ignore the debt. if debt storage failed, paying anyway would erase the only evidence of the debt; that is a fucking write-off, not recovery.
    }

    /** Checks a daily /paycash allowance without mutating the ledger. */
    public synchronized boolean canTransfer(UUID playerId, double amount, double dailyLimit) {
        long cents = amountToCents(amount);
        long limit = amountToCents(dailyLimit);
        String key = transferPath(playerId);
        String today = LocalDate.now(ZoneOffset.UTC).toString();
        long spent = data.getString(key + ".date", "").equals(today) ? data.getLong(key + ".cents", 0L) : 0L;
        return cents > 0 && limit > 0 && spent <= limit && cents <= limit - spent;
    }

    /** Persists a completed player-to-player transfer against the UTC daily allowance. */
    public synchronized boolean recordTransfer(UUID playerId, double amount) {
        long cents = amountToCents(amount);
        if (cents <= 0) return false;
        String key = transferPath(playerId);
        String today = LocalDate.now(ZoneOffset.UTC).toString();
        long spent = data.getString(key + ".date", "").equals(today) ? data.getLong(key + ".cents", 0L) : 0L;
        if (spent > Long.MAX_VALUE - cents) return false;
        String oldDate = data.getString(key + ".date", "");
        long oldSpent = data.getLong(key + ".cents", 0L);
        data.set(key + ".date", today);
        data.set(key + ".cents", spent + cents);
        if (save()) return true;
        data.set(key + ".date", oldDate); // undo the transfer marker if its daily limit cannot be saved. a limit that only exists until restart is not a limit; it is a decorative speed bump.
        data.set(key + ".cents", oldSpent);
        return false;
    }

    public static long amountToCents(double amount) {
        if (!Double.isFinite(amount) || amount <= 0) return 0L;
        try {
            return BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP)
                    .movePointRight(2).longValueExact();
        } catch (ArithmeticException invalid) {
            return 0L;
        }
    }

    public static double centsToAmount(long cents) {
        return BigDecimal.valueOf(cents, 2).doubleValue();
    }

    private boolean save() {
        try {
            store.save(data);
            return true;
        } catch (IOException error) {
            return false;
        }
    }

    private static String accountPath(UUID playerId) { return "accounts." + playerId; }
    private static String path(UUID playerId) { return accountPath(playerId) + ".cents"; }
    private static String pendingOverflowPath(UUID playerId) { return "pending-overflow." + playerId + ".cents"; }
    private static String debtPath(UUID playerId) { return "cash-debt." + playerId + ".cents"; }
    private static String transferPath(UUID playerId) { return "transfers." + playerId; }
}

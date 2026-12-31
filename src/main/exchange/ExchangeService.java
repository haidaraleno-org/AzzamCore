package azzam.core.exchange;


import azzam.core.economy.PlayerPointsBridge;
import azzam.core.economy.VaultBridge;
import azzam.core.storage.AtomicYamlStore;
import azzam.core.util.RupiahFormatter;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Executes Rupiah-to-Gems exchanges and journals every state transition. */
public final class ExchangeService {
    public record Result(boolean success, String message, String transactionId) {}

    private final JavaPlugin plugin;
    private final DailyRateService rates;
    private final VaultBridge economy;
    private final PlayerPointsBridge points;
    private final AtomicYamlStore transactionStore;
    private final AtomicYamlStore cooldownStore;
    private final YamlConfiguration transactions;
    private final YamlConfiguration cooldowns;
    private final ConcurrentHashMap<UUID, Long> cooldownUntil = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Boolean> inFlight = new ConcurrentHashMap<>();

    public ExchangeService(JavaPlugin plugin, DailyRateService rates, VaultBridge economy,
                           PlayerPointsBridge points, AtomicYamlStore transactionStore,
                           AtomicYamlStore cooldownStore) throws IOException {
        this.plugin = plugin;
        this.rates = rates;
        this.economy = economy;
        this.points = points;
        this.transactionStore = transactionStore;
        this.cooldownStore = cooldownStore;
        this.transactions = transactionStore.load();
        this.cooldowns = cooldownStore.load();
        // restore large-exchange cooldown deadlines after restart so reconnecting cannot bypass the rate-based delay. reconnect restores the remaining deadline; I am not turning a disconnect into a free cooldown coupon.
        var savedPlayers = cooldowns.getConfigurationSection("players");
        if (savedPlayers != null) for (String key : savedPlayers.getKeys(false)) {
            try {
                long until = cooldowns.getLong("players." + key + ".until-epoch-ms", 0L);
                UUID uuid = UUID.fromString(key);
                if (until > System.currentTimeMillis()) cooldownUntil.put(uuid, until);
            } catch (IllegalArgumentException ignored) { /* Ignore malformed UUID keys while preserving the rest of the cooldown ledger. */ }
        }
        warnAboutInterruptedTransactions();
    }

    public Result exchange(Player player, int gems) {
        UUID uuid = player.getUniqueId();
        if (gems < 1) return new Result(false, "You must exchange at least 1 Gem.", null);
        int maximum = plugin.getConfig().getInt("exchange.maximum-gems-per-transaction", 10_000);
        if (gems > maximum) return new Result(false, "The per-transaction limit is " + maximum + " Gems.", null);
        if (inFlight.putIfAbsent(uuid, Boolean.TRUE) != null) {
            return new Result(false, "Your previous exchange is still being processed.", null);
        }

        String transactionId = null;
        try {
            // apply persistent anti-spam cooldown only to exchanges of 1,000 Gems or more. small exchanges stay in the quick lane; I would rather reserve the longer wait for amounts that justify it.
            long remainingCooldown = cooldownRemainingMillis(uuid);
            if (remainingCooldown > 0) return new Result(false, "You can exchange Gems again in " + formatCooldown(remainingCooldown) + ".", null);
            // refresh the UTC date before pricing an exchange, so a delayed server tick cannot use yesterday's rate. UTC is refreshed before pricing; yesterday’s rate is not a souvenir I want anybody buying.
            rates.rollIfUtcDayChanged();
            long rate = rates.currentRate();
            if (rate < 1L) return new Result(false, "Today's exchange rate is not available. Contact staff.", null);
            long totalIdr;
            try {
                totalIdr = Math.multiplyExact(rate, (long) gems);
                if (totalIdr > VaultBridge.MAX_EXACT_INTEGER_AMOUNT) {
                    return new Result(false, "That exchange exceeds the exact Rupiah amount supported by the economy provider.", null);
                }
            } catch (ArithmeticException overflow) {
                return new Result(false, "That exchange amount is too large.", null);
            }
            double balance = economy.balance(player);
            if (!Double.isFinite(balance) || balance < totalIdr) {
                // show Rupiah with Indonesian thousands/decimal separators and an explicit currency prefix. Rupiah belongs on the receipt; I have seen bare numbers start arguments that a currency label would have prevented.
                return new Result(false, "Insufficient Rupiah. Required: " + RupiahFormatter.format(totalIdr) + ".", null);
            }

            String id = "EX-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
            transactionId = id;
            String base = "transactions." + id + ".";
            put(base + "player-uuid", uuid.toString());
            put(base + "player-name", player.getName());
            put(base + "gems", gems);
            put(base + "rupiah", totalIdr);
            put(base + "rate", rate);
            put(base + "utc-date", LocalDate.now(ZoneOffset.UTC).toString());
            put(base + "created-at-utc", Instant.now().toString());
            put(base + "status", "STARTED");
            persistTransactions();

            if (!economy.withdraw(player, totalIdr)) {
                put(base + "status", "WITHDRAW_FAILED");
                persistTransactions();
                log("EXCHANGE_FAILED", id + " player=" + uuid + " gems=" + gems + " rupiah=" + totalIdr + " reason=withdraw_failed");
                return new Result(false, "The Rupiah payment was declined. No Gems were granted.", id);
            }

            put(base + "status", "RUPIAH_DEBITED");
            put(base + "debited-at-utc", Instant.now().toString());
            persistTransactions();

            if (points.give(uuid, gems)) {
                put(base + "status", "COMPLETE");
                put(base + "completed-at-utc", Instant.now().toString());
                persistTransactions();
                // start the value-based cooldown only after both the Rupiah debit and Gems credit succeed. a failed exchange should not charge a cooldown tax; the command and GUI share one clock for a reason.
                try { applyCooldown(uuid, gems, rate); }
                catch (IOException cooldownError) { plugin.getLogger().severe("Could not persist Gems exchange cooldown for " + uuid + ": " + cooldownError.getMessage()); }
                log("EXCHANGE_COMPLETE", id + " player=" + uuid + " gems=" + gems + " rupiah=" + totalIdr + " rate=" + rate);
                // show both the total and per-Gem rate in Rupiah. the intent record lands before Vault is called; after a provider failure, I want an actual transaction ID to inspect, not a vague maybe.
                return new Result(true, "Exchanged " + RupiahFormatter.format(totalIdr) + " for " + gems + " Gems at " + RupiahFormatter.format(rate) + " per Gem.", id);
            }

            // persist a refund-intent state before calling Vault so a crash after deposit is recognizable. a rejected provider call must not leave the player holding the bill.
            put(base + "status", "REFUND_STARTING");
            put(base + "refund-started-at-utc", Instant.now().toString());
            persistTransactions();
            boolean refunded = economy.depositBankWithdrawal(player, totalIdr); // a transaction refund restores the exact debit and bypasses income reduction. refunds are not income; applying the reduction again would make the player pay twice for the same failed exchange, which is a pretty nasty bit of shit accounting.
            put(base + "status", refunded ? "REFUNDED" : "REFUND_REQUIRED");
            put(base + "resolution-at-utc", Instant.now().toString());
            persistTransactions();
            log(refunded ? "EXCHANGE_REFUNDED" : "EXCHANGE_REFUND_REQUIRED",
                    id + " player=" + uuid + " gems=" + gems + " rupiah=" + totalIdr);
            if (refunded) return new Result(false, "Gems could not be credited. Your Rupiah was refunded.", id);
            return new Result(false, "Gems could not be credited and the automatic refund failed. Keep transaction ID " + id + " and contact staff.", id);
        } catch (Exception error) {
            plugin.getLogger().severe("Exchange processing failed for " + player.getUniqueId() + ": " + error.getMessage());
            return new Result(false, "The exchange could not be confirmed. Contact staff before retrying. "
                    + (transactionId == null ? "" : "Transaction: " + transactionId), transactionId);
        } finally {
            inFlight.remove(uuid);
        }
    }

    // expose the same cooldown formula to GUI previews and command-side validation. I would rather have one slightly boring formula than two clocks that disagree in public.
    public long previewCooldownSeconds(int gems, long rate) {
        int threshold = Math.max(1, plugin.getConfig().getInt("exchange.cooldown-threshold-gems", 1000));
        long rupiahPerSecond = Math.max(1L, plugin.getConfig().getLong("exchange.cooldown-rupiah-per-second", 10_000_000_000L));
        return ExchangeCooldownMath.seconds(rate, gems, threshold, rupiahPerSecond);
    }

    public long cooldownRemainingMillis(UUID uuid) {
        long remaining = cooldownUntil.getOrDefault(uuid, 0L) - System.currentTimeMillis();
        if (remaining <= 0L) { cooldownUntil.remove(uuid); return 0L; }
        return remaining;
    }

    public boolean isOnCooldown(UUID uuid) { return cooldownRemainingMillis(uuid) > 0L; }

    public static String formatCooldown(long millis) {
        long seconds = Math.max(1L, (millis + 999L) / 1000L);
        long hours = seconds / 3600L; seconds %= 3600L;
        long minutes = seconds / 60L; seconds %= 60L;
        if (hours > 0) return hours + "h " + minutes + "m";
        if (minutes > 0) return minutes + "m " + seconds + "s";
        return seconds + "s";
    }

    private synchronized void applyCooldown(UUID uuid, int gems, long rate) throws IOException {
        long seconds = previewCooldownSeconds(gems, rate);
        if (seconds <= 0L) return;
        long until = Math.addExact(System.currentTimeMillis(), Math.multiplyExact(seconds, 1000L));
        cooldownUntil.put(uuid, until);
        // persist the deadline and the rate/amount used so cooldowns survive relogs and server restarts. I am not asking the player to remember state that the server promised to persist.
        cooldowns.set("players." + uuid + ".until-epoch-ms", until);
        cooldowns.set("players." + uuid + ".gems", gems);
        cooldowns.set("players." + uuid + ".rate", rate);
        cooldowns.set("players." + uuid + ".updated-at-utc", Instant.now().toString());
        cooldownStore.save(cooldowns);
    }

    public String status(String id) {
        String path = "transactions." + id + ".";
        if (!transactions.contains(path + "status")) return null;
        // transaction inspection keeps the Rupiah label used in player-facing exchange messages. bare amounts invite confusion, and nobody needs another support ticket over a missing currency symbol.
        return "id=" + id + ", status=" + transactions.getString(path + "status")
                + ", player=" + transactions.getString(path + "player-name")
                + ", gems=" + transactions.getInt(path + "gems")
                + ", rupiah=" + RupiahFormatter.format(transactions.getLong(path + "rupiah"));
    }

    public java.util.List<String> transactionIds(int limit) {
        var section = transactions.getConfigurationSection("transactions");
        if (section == null || limit < 1) return java.util.List.of();
        // provide a bounded list of transaction IDs for authorized staff command completion. the full ledger is not an autocomplete payload; suggestions should not become a bulk data-export feature by accident.
        return section.getKeys(false).stream().sorted(java.util.Comparator.reverseOrder()).limit(limit).toList();
    }

    public java.util.List<String> resolvableTransactionIds(int limit) {
        var section = transactions.getConfigurationSection("transactions");
        if (section == null || limit < 1) return java.util.List.of();
        // resolve-command completion excludes transactions that are already complete or cannot be reconciled. Completed entries are not mysteries to solve; the recovery list is for the ones with an actual loose end.
        java.util.Set<String> pending = java.util.Set.of(
                "STARTED", "RUPIAH_DEBITED", "REFUND_STARTING", "REFUND_REQUIRED", "MANUAL_REFUND_STARTING");
        return section.getKeys(false).stream()
                .filter(id -> pending.contains(transactions.getString("transactions." + id + ".status", "")))
                .sorted(java.util.Comparator.reverseOrder()).limit(limit).toList();
    }

    public boolean resolve(String id, String resolution) throws Exception {
        String base = "transactions." + id + ".";
        String status = transactions.getString(base + "status", "");
        if (!status.equals("STARTED") && !status.equals("RUPIAH_DEBITED")
                && !status.equals("REFUND_STARTING") && !status.equals("REFUND_REQUIRED")
                && !status.equals("MANUAL_REFUND_STARTING")) return false;
        if (resolution.equalsIgnoreCase("delivered")) {
            put(base + "status", "MANUALLY_MARKED_DELIVERED");
            put(base + "resolved-at-utc", Instant.now().toString());
            persistTransactions();
            log("EXCHANGE_MANUALLY_RESOLVED_DELIVERED", id);
            return true;
        }
        if (resolution.equalsIgnoreCase("refunded")) {
            // allow staff to record a refund that they independently confirmed already reached the player's balance.
            put(base + "status", "MANUALLY_CONFIRMED_REFUNDED");
            put(base + "resolved-at-utc", Instant.now().toString());
            persistTransactions();
            log("EXCHANGE_MANUALLY_CONFIRMED_REFUNDED", id);
            return true;
        }
        if (resolution.equalsIgnoreCase("refund")) {
            UUID uuid = UUID.fromString(transactions.getString(base + "player-uuid"));
            OfflinePlayer player = plugin.getServer().getOfflinePlayer(uuid);
            long amount = transactions.getLong(base + "rupiah", 0L);
            if (amount < 1L) return false;
            // write an intent before a staff-triggered refund; inspect the balance before retrying an uncertain intent. I require evidence before repeating a debit or credit; blindly retrying a half-seen refund is how the ledger gets fucked.
            put(base + "status", "MANUAL_REFUND_STARTING");
            put(base + "refund-started-at-utc", Instant.now().toString());
            persistTransactions();
            if (!economy.depositBankWithdrawal(player, amount)) { // manual refunds restore existing funds without the server-income multiplier.
                put(base + "status", "REFUND_REQUIRED");
                put(base + "last-refund-failed-at-utc", Instant.now().toString());
                persistTransactions();
                return false;
            }
            put(base + "status", "MANUALLY_REFUNDED");
            put(base + "resolved-at-utc", Instant.now().toString());
            persistTransactions();
            log("EXCHANGE_MANUALLY_REFUNDED", id + " player=" + uuid + " rupiah=" + amount);
            return true;
        }
        return false;
    }

    private void warnAboutInterruptedTransactions() {
        for (String key : transactions.getConfigurationSection("transactions") == null
                ? java.util.Set.<String>of() : transactions.getConfigurationSection("transactions").getKeys(false)) {
            String status = transactions.getString("transactions." + key + ".status", "");
            if (status.equals("STARTED") || status.equals("RUPIAH_DEBITED") || status.equals("REFUND_STARTING")
                    || status.equals("REFUND_REQUIRED") || status.equals("MANUAL_REFUND_STARTING")) {
                plugin.getLogger().warning("Exchange " + key + " requires manual review (status=" + status + "). Do not blindly retry or refund it.");
            }
        }
    }

    private void put(String path, Object value) {
        transactions.set(path, value);
    }

    private void persistTransactions() throws IOException {
        transactionStore.save(transactions);
    }

    private void log(String event, String line) {
        plugin.getLogger().info("[" + event + "] " + line);
        plugin.getDataFolder().mkdirs();
        try {
            java.nio.file.Files.writeString(
                    plugin.getDataFolder().toPath().resolve("transactions.log"),
                    Instant.now() + " UTC " + event + " " + line + System.lineSeparator(),
                    java.nio.charset.StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND
            );
        } catch (IOException error) {
            plugin.getLogger().severe("Could not append transaction log: " + error.getMessage());
        }
    }
}

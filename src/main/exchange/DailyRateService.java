package azzam.core.exchange;


import azzam.core.storage.AtomicYamlStore;
import azzam.core.util.UtcRateMath;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.function.Consumer;

/** Maintains exactly one persisted IDR-per-Gem rate for each UTC calendar date. */
public final class DailyRateService {
    private final JavaPlugin plugin;
    private final AtomicYamlStore stateStore;
    private final AtomicYamlStore historyStore;
    private final SecureRandom random = new SecureRandom();
    private YamlConfiguration state;
    private YamlConfiguration history;
    private boolean stateNeedsSave;
    // install the plugin callback before loading/rolling the rate so a missed UTC-day change can be announced after restart. The callback must exist before the first read; an empty-server startup still has a calendar.
    private Consumer<RateChange> changeListener = change -> {};

    public record RateChange(String utcDate, long previousRate, long newRate, String source) {}

    public DailyRateService(JavaPlugin plugin, AtomicYamlStore stateStore) throws IOException {
        this(plugin, stateStore, null);
    }

    // install the broadcaster before the initial UTC rollover so a date change during server downtime is announced on startup too. the broadcaster exists before date recovery; I am not losing a notice because the listener arrived late.
    public DailyRateService(JavaPlugin plugin, AtomicYamlStore stateStore, Consumer<RateChange> listener) throws IOException {
        this.plugin = plugin;
        this.stateStore = stateStore;
        this.historyStore = new AtomicYamlStore(stateStore.path().resolveSibling("rate-history.yml"));
        this.changeListener = listener == null ? change -> {} : listener;
        this.state = stateStore.load();
        this.history = historyStore.load();
        rollIfUtcDayChanged();
    }

    // allow the plugin to replace or disable the notification sink without changing the persisted-rate service. the sink can be replaced independently; I prefer that seam to one giant service with too many jobs.
    public synchronized void setChangeListener(Consumer<RateChange> listener) {
        this.changeListener = listener == null ? change -> {} : listener;
    }

    public synchronized void rollIfUtcDayChanged() throws IOException {
        // UTC LocalDate is the only day key; server/Jakarta timezone settings are never consulted. Local timezones are a petty little bastard in a persisted ledger, so the clock is deliberately explicit.
        LocalDate utcToday = UtcRateMath.utcDate(Instant.now());
        String day = utcToday.toString();
        String storedDay = state.getString("exchange.utc-date", "");
        long storedRate = state.getLong("exchange.idr-per-gem", 0L);

        if (Objects.equals(storedDay, day) && storedRate > 0L) {
            long historicalRate = history.getLong("rates." + day + ".idr-per-gem", 0L);
            if (historicalRate < 1L) {
                // backfill history if this is an upgrade from an earlier state file without a rate ledger. The recovered notice follows the durable mirror; I will not announce a state the disk never accepted.
                writeHistory(day, storedRate, state.getString("exchange.source", "recovered"),
                        state.getString("exchange.generated-at-utc", Instant.now().toString()));
                return;
            }
            if (historicalRate != storedRate) {
                // recover the journaled rate when a crash lands between the history write and state snapshot. the durable choice wins; I am not inventing a replacement after the fact.
                YamlConfiguration updatedState = copy(state);
                updatedState.set("exchange.idr-per-gem", historicalRate);
                updatedState.set("exchange.source", history.getString("rates." + day + ".source", "recovered"));
                updatedState.set("exchange.generated-at-utc", history.getString("rates." + day + ".generated-at-utc", Instant.now().toString()));
                persistState(updatedState);
                // announce a recovered, already-journaled rate change once the state mirror is durable. a recovery message and a fresh daily roll are not interchangeable; the console should not rewrite yesterday's events into a neat story.
                announceChange(day, storedRate, historicalRate, updatedState.getString("exchange.source", "recovered"));
                plugin.getLogger().warning("Recovered the UTC rate for " + day + " from rate-history.yml after a state mismatch.");
            } else if (stateNeedsSave) {
                // retry the pending state snapshot before allowing another exchange. today's rate has already been chosen; I refuse to reroll the same calendar day.
                persistState(state);
            }
            return;
        }

        long historicalRate = history.getLong("rates." + day + ".idr-per-gem", 0L);
        // retain the prior rate for the UTC rollover announcement. Windows/Jakarta local time can stay out of this one; the ledger rolls at UTC midnight, not whenever a machine feels like it.
        long previousRate = storedRate;
        String source;
        String generatedAt;
        long selectedRate;
        if (historicalRate > 0L) {
            // recover today's already-recorded rate after a crash before state.yml was replaced. I would rather recover yesterday’s boring truth than roll a shiny new number and call it luck.
            selectedRate = historicalRate;
            source = history.getString("rates." + day + ".source", "recovered");
            generatedAt = history.getString("rates." + day + ".generated-at-utc", Instant.now().toString());
        } else {
            long minimum = plugin.getConfig().getLong("exchange.minimum-idr-per-gem", 500_000L);
            long maximum = plugin.getConfig().getLong("exchange.maximum-idr-per-gem", 1_500_000L);
            validateBounds(minimum, maximum);
            selectedRate = minimum == maximum ? minimum : random.nextLong(minimum, Math.addExact(maximum, 1L));
            source = "automatic";
            generatedAt = Instant.now().toString();
            // journal the selected daily rate before updating state.yml so a restart cannot choose a second value for the same date.
            writeHistory(day, selectedRate, source, generatedAt);
        }

        YamlConfiguration updatedState = copy(state);
        updatedState.set("exchange.utc-date", day);
        updatedState.set("exchange.idr-per-gem", selectedRate);
        updatedState.set("exchange.generated-at-utc", generatedAt);
        updatedState.set("exchange.source", source);
        persistState(updatedState);
        // the server log presents the daily rate in Indonesian Rupiah, just like player receipts. console output should be readable without a side quest in currency archaeology.
        plugin.getLogger().info("Loaded AZZAM SERVER exchange rate for UTC date " + day + ": "
                + azzam.core.util.RupiahFormatter.format(selectedRate) + " per Gem (source=" + source + ").");
        // only broadcast a calendar rollover when a previous daily rate existed and the rate actually changed. I refuse to announce a dramatic update when the number did not move an inch.
        if (previousRate > 0L && previousRate != selectedRate) announceChange(day, previousRate, selectedRate, source);
    }

    public synchronized long currentRate() {
        return state.getLong("exchange.idr-per-gem", 0L);
    }

    public synchronized String currentUtcDate() {
        return state.getString("exchange.utc-date", "unknown");
    }

    public synchronized boolean setManualRate(long rate) throws IOException {
        long maxManual = plugin.getConfig().getLong("exchange.maximum-manual-idr-per-gem", 1_000_000_000_000L);
        if (rate < 1L || rate > maxManual) {
            return false;
        }
        LocalDate today = UtcRateMath.utcDate(Instant.now());
        String day = today.toString();
        long previousRate = state.getLong("exchange.idr-per-gem", 0L);
        String changedAt = Instant.now().toString();
        // retain this UTC day's generated baseline so console reset restores today's automatic value, not a new random roll. local-date shortcuts can still fuck up the reset story even when the ledger itself is UTC.
        long automaticBaseline = history.getLong("rates." + day + ".automatic-idr-per-gem", 0L);
        if (automaticBaseline < 1L && !"console-manual".equalsIgnoreCase(state.getString("exchange.source", ""))) {
            automaticBaseline = previousRate;
        }
        writeHistory(day, rate, "console-manual", changedAt, automaticBaseline > 0L ? automaticBaseline : null);
        YamlConfiguration updatedState = copy(state);
        updatedState.set("exchange.utc-date", day);
        updatedState.set("exchange.idr-per-gem", rate);
        updatedState.set("exchange.generated-at-utc", changedAt);
        updatedState.set("exchange.source", "console-manual");
        persistState(updatedState);
        // manual overrides use their own broadcast type and are announced only after both durable writes succeed. I wait for both writes; a failed save does not deserve a victory broadcast.
        if (previousRate > 0L && previousRate != rate) announceChange(day, previousRate, rate, "console-manual");
        return true;
    }

    /** Console-only command calls this to restore the automatic value originally generated for today's UTC date. */
    public synchronized boolean resetManualRate() throws IOException {
        String day = UtcRateMath.utcDate(Instant.now()).toString();
        if (!day.equals(state.getString("exchange.utc-date", ""))
                || !"console-manual".equalsIgnoreCase(state.getString("exchange.source", ""))) return false;
        long automaticBaseline = history.getLong("rates." + day + ".automatic-idr-per-gem", 0L);
        if (automaticBaseline < 1L) return false;
        long previousRate = currentRate();
        String changedAt = Instant.now().toString();
        // journal the restored automatic baseline before updating state so a crash cannot re-apply the manual override.
        writeHistory(day, automaticBaseline, "console-reset", changedAt, automaticBaseline);
        YamlConfiguration updatedState = copy(state);
        updatedState.set("exchange.idr-per-gem", automaticBaseline);
        updatedState.set("exchange.generated-at-utc", changedAt);
        updatedState.set("exchange.source", "console-reset");
        persistState(updatedState);
        if (previousRate != automaticBaseline) announceChange(day, previousRate, automaticBaseline, "console-reset");
        return true;
    }

    private void announceChange(String day, long previousRate, long newRate, String source) {
        if (previousRate != newRate) changeListener.accept(new RateChange(day, previousRate, newRate, source));
    }

    public long millisecondsUntilNextUtcMidnight() {
        Instant now = Instant.now();
        Instant nextMidnight = UtcRateMath.nextUtcMidnight(now);
        return Math.max(1L, nextMidnight.toEpochMilli() - now.toEpochMilli());
    }


    private YamlConfiguration copy(YamlConfiguration source) throws IOException {
        YamlConfiguration copy = new YamlConfiguration();
        try {
            copy.loadFromString(source.saveToString());
        } catch (InvalidConfigurationException error) {
            throw new IOException("Could not copy the current exchange state safely.", error);
        }
        return copy;
    }

    private void persistState(YamlConfiguration updatedState) throws IOException {
        // keep the durable-history-backed rate active in memory but mark the mirror dirty until the state write succeeds.
        state = updatedState;
        stateNeedsSave = true;
        stateStore.save(updatedState);
        stateNeedsSave = false;
    }

    private void writeHistory(String day, long rate, String source, String generatedAt) throws IOException {
        writeHistory(day, rate, source, generatedAt, null);
    }

    private void writeHistory(String day, long rate, String source, String generatedAt, Long automaticBaseline) throws IOException {
        // publish the copied history only after its durable write succeeds; memory does not get to declare a history entry real before the disk has it.
        YamlConfiguration updated = new YamlConfiguration();
        try {
            updated.loadFromString(history.saveToString());
        } catch (InvalidConfigurationException error) {
            throw new IOException("Could not copy the current exchange history safely.", error);
        }
        String base = "rates." + day;
        updated.set(base + ".idr-per-gem", rate);
        updated.set(base + ".source", source);
        updated.set(base + ".generated-at-utc", generatedAt);
        // preserve the first automatic UTC baseline across manual changes and resets for the same date.
        // an automatic/initial UTC generation is the reset baseline; later manual/reset writes only update the active value.
        if (automaticBaseline == null && (source.equals("automatic") || source.equals("initial-default"))
                && !updated.contains(base + ".automatic-idr-per-gem")) automaticBaseline = rate;
        if (automaticBaseline != null && automaticBaseline > 0L && !updated.contains(base + ".automatic-idr-per-gem")) {
            updated.set(base + ".automatic-idr-per-gem", automaticBaseline);
        }
        historyStore.save(updated);
        history = updated;
    }

    private void validateBounds(long minimum, long maximum) {
        if (minimum < 1L || maximum < minimum || maximum == Long.MAX_VALUE) {
            throw new IllegalStateException("Invalid exchange rate bounds. Require 1 <= minimum <= maximum < Long.MAX_VALUE.");
        }
    }
}

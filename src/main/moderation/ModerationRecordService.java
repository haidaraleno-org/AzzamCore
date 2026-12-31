package azzam.core.moderation;


import azzam.core.storage.AtomicYamlStore;
import azzam.core.util.UtcTimestampFormatter;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Persistent warning history used by /warn, /warnings, and /clearwarnings. */
public final class ModerationRecordService {
    private final AtomicYamlStore store;
    private final YamlConfiguration data;

    public ModerationRecordService(AtomicYamlStore store) throws IOException {
        this.store = store;
        this.data = store.load();
    }

    public synchronized int add(UUID target, String targetName, String moderator, String reason) throws IOException {
        String path = "warnings." + target + ".entries";
        List<Map<?, ?>> existing = new ArrayList<>(data.getMapList(path));
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("target-name", targetName);
        entry.put("moderator", moderator);
        entry.put("reason", reason);
        entry.put("created-at-utc", Instant.now().toString());
        existing.add(entry);
        data.set(path, existing);
        store.save(data);
        return existing.size();
    }

    // expose warning presence so /warnings, /unwarn, and /clearwarnings suggest only players with records.
    public synchronized boolean hasWarnings(UUID target) {
        return !data.getMapList("warnings." + target + ".entries").isEmpty();
    }

    public synchronized List<String> list(UUID target) {
        List<Map<?, ?>> entries = data.getMapList("warnings." + target + ".entries");
        List<String> result = new ArrayList<>();
        int number = 0;
        for (Map<?, ?> entry : entries) {
            number++;
            // map<?, ?> cannot use typed getOrDefault values; read optional audit fields defensively.
            Object createdValue = entry.containsKey("created-at-utc") ? entry.get("created-at-utc") : "unknown";
            // warning history displays UTC as a readable date/time instead of the raw ISO T/Z timestamp.
            String created = UtcTimestampFormatter.formatOrOriginal(String.valueOf(createdValue));
            Object moderator = entry.containsKey("moderator") ? entry.get("moderator") : "unknown";
            Object reason = entry.containsKey("reason") ? entry.get("reason") : "No reason";
            result.add(number + ". " + created + " — by " + moderator + ": " + reason);
        }
        return List.copyOf(result);
    }

    // remove only the newest warning so staff can correct a mistaken record without deleting the complete history.
    public synchronized boolean removeLatest(UUID target) throws IOException {
        String path = "warnings." + target + ".entries";
        List<Map<?, ?>> entries = new ArrayList<>(data.getMapList(path));
        if (entries.isEmpty()) return false;
        entries.remove(entries.size() - 1);
        if (entries.isEmpty()) data.set("warnings." + target, null);
        else data.set(path, entries);
        store.save(data);
        return true;
    }

    public synchronized int clear(UUID target) throws IOException {
        int count = data.getMapList("warnings." + target + ".entries").size();
        data.set("warnings." + target, null);
        store.save(data);
        return count;
    }
}

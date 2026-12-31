package azzam.core.npc;


import azzam.core.storage.AtomicYamlStore;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.util.Locale;
import java.util.UUID;

/** Persistent staff-managed spawn locations for the four AzzamCore NPCs. */
public final class NpcLocationStore {
    private final AtomicYamlStore store;
    private final YamlConfiguration data;

    public NpcLocationStore(AtomicYamlStore store) throws IOException {
        this.store = store;
        this.data = store.load();
    }

    /** Saves an NPC's exact world, position, facing, and optional display name into npc.yml. */
    public synchronized boolean save(String reference, Location location, String displayName) {
        if (reference == null || location == null || location.getWorld() == null) return false;
        String base = path(reference);
        String previous = data.saveToString();
        data.set(base + ".world", location.getWorld().getName());
        data.set(base + ".world-uuid", location.getWorld().getUID().toString());
        data.set(base + ".x", location.getX());
        data.set(base + ".y", location.getY());
        data.set(base + ".z", location.getZ());
        data.set(base + ".yaw", location.getYaw());
        data.set(base + ".pitch", location.getPitch());
        if (displayName == null || displayName.isBlank()) data.set(base + ".display-name", null);
        else data.set(base + ".display-name", displayName.trim());
        // writing the new Guard reference clears its previous Sentinel key atomically, preventing stale NPC resurrection.
        if (reference.equalsIgnoreCase("guard")) data.set(path("sentinel"), null);
        return persistOrRollback(previous, "Could not save NPC location " + reference);
    }

    /** Reads a saved location only when its world is currently loaded; unavailable worlds are not deleted. */
    public synchronized StoredNpc get(String reference) {
        String base = path(reference);
        String worldName = data.getString(base + ".world", "");
        // transparently migrate the previous public `sentinel` key to the simpler `guard` reference. entity metadata is not immortality; another plugin can still remove the poor thing.
        if (worldName.isBlank() && reference.equalsIgnoreCase("guard")) {
            String legacyBase = path("sentinel");
            String legacyWorld = data.getString(legacyBase + ".world", "");
            if (!legacyWorld.isBlank()) {
                String previous = data.saveToString();
                for (String child : data.getConfigurationSection(legacyBase).getKeys(false)) {
                    data.set(base + "." + child, data.get(legacyBase + "." + child));
                }
                data.set(legacyBase, null);
                if (!persistOrRollback(previous, "Could not migrate legacy Sentinel NPC location")) return null;
                worldName = data.getString(base + ".world", "");
            }
        }
        if (worldName.isBlank()) return null;
        World world = null;
        String worldUuid = data.getString(base + ".world-uuid", "");
        if (!worldUuid.isBlank()) {
            try { world = Bukkit.getWorld(UUID.fromString(worldUuid)); }
            catch (IllegalArgumentException ignored) { /* Fall back to the stable configured world name below. */ }
        }
        if (world == null) world = Bukkit.getWorld(worldName);
        if (world == null) return null;
        Location location = new Location(world,
                data.getDouble(base + ".x"), data.getDouble(base + ".y"), data.getDouble(base + ".z"),
                (float) data.getDouble(base + ".yaw"), (float) data.getDouble(base + ".pitch"));
        return new StoredNpc(reference.toLowerCase(Locale.ROOT), location,
                data.getString(base + ".display-name", ""));
    }

    /** Removes only the requested saved NPC location; no quest progress or bank data is touched. */
    public synchronized boolean clear(String reference) {
        if (reference == null) return false;
        String previous = data.saveToString();
        data.set(path(reference), null);
        // deleting Guard also clears the legacy Sentinel key so the old position cannot return on restart. the next restart should not have to guess what i meant.
        if (reference.equalsIgnoreCase("guard")) data.set(path("sentinel"), null);
        return persistOrRollback(previous, "Could not remove saved NPC location " + reference);
    }

    public synchronized boolean clearAll() {
        String previous = data.saveToString();
        data.set("npcs", null);
        return persistOrRollback(previous, "Could not clear saved AzzamCore NPC locations");
    }

    // clear multiple NPC references in one atomic npc.yml write before their entities are removed.
    public synchronized boolean clearMany(String... references) {
        if (references == null || references.length == 0) return true;
        String previous = data.saveToString();
        for (String reference : references) {
            if (reference != null) {
                data.set(path(reference), null);
                // a bulk Guard removal also clears its previous Sentinel storage alias.
                if (reference.equalsIgnoreCase("guard")) data.set(path("sentinel"), null);
            }
        }
        return persistOrRollback(previous, "Could not clear saved AzzamCore NPC locations");
    }

    private boolean persistOrRollback(String previous, String errorMessage) {
        try {
            store.save(data);
            return true;
        } catch (IOException error) {
            try { data.loadFromString(previous); }
            catch (InvalidConfigurationException rollbackError) { error.addSuppressed(rollbackError); }
            return false;
        }
    }

    private static String path(String reference) {
        String normalized = reference.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
        return "npcs." + normalized;
    }

    public record StoredNpc(String reference, Location location, String displayName) {}
}

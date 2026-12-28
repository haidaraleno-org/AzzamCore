package id.azzam.server.core.economy;

import id.azzam.server.core.storage.AtomicYamlStore;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.util.UUID;

/** Persistent per-player premium vault. Locked higher-tier slots remain stored after a downgrade. */
public final class VaultMenuService implements Listener {
    private final JavaPlugin plugin;
    private final AtomicYamlStore store;

    public VaultMenuService(JavaPlugin plugin, AtomicYamlStore store) {
        this.plugin = plugin;
        this.store = store;
    }

    public void open(Player player) {
        // Changed: every premium rank from VIP upward receives a persistent vault, growing from 9 to 54 slots.
        int rows = player.hasPermission("azzamcore.vault.rows.6") ? 6
                : player.hasPermission("azzamcore.vault.rows.5") ? 5
                : player.hasPermission("azzamcore.vault.rows.4") ? 4
                : player.hasPermission("azzamcore.vault.rows.3") ? 3
                : player.hasPermission("azzamcore.vault.rows.2") ? 2
                : player.hasPermission("azzamcore.vault.rows.1") ? 1 : 0;
        if (!player.hasPermission("azzamcore.vault") || rows < 1) {
            sendRanks(player, "§cYour rank does not include a personal vault.");
            return;
        }
        int size = rows * 9;
        try {
            YamlConfiguration data = store.load();
            UUID uuid = player.getUniqueId();
            Holder holder = new Holder(uuid, size);
            Inventory inventory = Bukkit.createInventory(holder, size, "Personal Vault");
            holder.inventory = inventory;
            for (int slot = 0; slot < size; slot++) {
                ItemStack item = data.getItemStack(path(uuid, slot));
                if (item != null) inventory.setItem(slot, item);
            }
            player.openInventory(inventory);
        } catch (IOException error) {
            plugin.getLogger().severe("Could not open vault for " + uuidOf(player) + ": " + error.getMessage());
            sendRanks(player, "§cYour vault could not be loaded. Contact staff before trying again.");
        }
    }

    @EventHandler
    public void onVaultClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) return;
        // Changed: save after Bukkit has applied the inventory transaction, including shift-clicks.
        Bukkit.getScheduler().runTask(plugin, () -> save(holder));
    }

    @EventHandler
    public void onVaultDrag(InventoryDragEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) return;
        Bukkit.getScheduler().runTask(plugin, () -> save(holder));
    }

    @EventHandler
    public void onVaultClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder holder)) return;
        save(holder);
    }

    private synchronized void save(Holder holder) {
        try {
            YamlConfiguration data = store.load();
            // Changed: only overwrite visible slots; hidden high-tier slots survive rank downgrades unchanged.
            for (int slot = 0; slot < holder.size; slot++) {
                data.set(path(holder.uuid, slot), holder.inventory.getItem(slot));
            }
            store.save(data);
        } catch (IOException error) {
            plugin.getLogger().severe("Could not persist vault for " + holder.uuid + ": " + error.getMessage());
        }
    }

    // Changed: route vault feedback through the configured rank identity and keep its brackets white.
    private void sendRanks(Player player, String message) {
        String prefix = plugin.getConfig().getString("messages.action-prefixes.ranks", "&f[&fAzzamRanks&f] &r");
        player.sendMessage(ChatColor.translateAlternateColorCodes('&', prefix + message));
    }

    private static String path(UUID uuid, int slot) { return uuid + ".slots." + slot; }
    private static String uuidOf(Player player) { return player.getUniqueId().toString(); }

    private static final class Holder implements InventoryHolder {
        private final UUID uuid;
        private final int size;
        private Inventory inventory;
        private Holder(UUID uuid, int size) { this.uuid = uuid; this.size = size; }
        @Override public Inventory getInventory() { return inventory; }
    }
}

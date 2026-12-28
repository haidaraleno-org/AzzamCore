package id.azzam.server.core.rank;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

/** Delivers AzzamCore's live remaining-time notice when LPC blocks muted chat. */
public final class MutedChatListener implements Listener {
    private final JavaPlugin plugin;
    private final RankMuteService mutes;

    public MutedChatListener(JavaPlugin plugin, RankMuteService mutes) {
        this.plugin = plugin;
        this.mutes = mutes;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onMutedChat(io.papermc.paper.event.player.AsyncChatEvent event) {
        var player = event.getPlayer();
        if (!mutes.isDirectlyMuted(player)) return;

        // Changed: cancel the muted message and schedule the live countdown notice safely on the main server thread.
        event.setCancelled(true);
        String template = plugin.getConfig().getString("moderation.muted-chat-message",
                "&cYou are currently muted. &7Time remaining: &f%time_remaining%");
        String message = template.replace("%time_remaining%", mutes.remainingTime(player));
        if (!message.isBlank()) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) player.sendMessage(ChatColor.translateAlternateColorCodes('&', message));
            });
        }
    }
}

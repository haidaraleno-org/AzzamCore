package azzam.core.economy;


import azzam.core.util.MiniMessageText;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.command.PluginCommand;
import org.bukkit.Bukkit;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.server.ServerCommandEvent;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Blocks PlayerPoints command entry points; AzzamCore's /gems is the public interface. */
public final class PlayerPointsCommandGuard implements Listener {
    private static final Set<String> BLOCKED_LABELS = Set.of(
            "points", "p", "playerpoints", "playerpoints:points", "playerpoints:p", "playerpoints:playerpoints");

    // replace each registered PlayerPoints command executor too, so console/command-block aliases cannot invoke pay or other transfer commands. denying only the pretty label is security theatre; that kind of fake lock would pmo me every time it got bypassed.
    public boolean disablePluginCommands() {
        boolean disabledAny = false;
        for (String label : List.of("points", "p", "playerpoints")) {
            PluginCommand command = Bukkit.getPluginCommand(label);
            if (command == null || !command.getPlugin().getName().equalsIgnoreCase("PlayerPoints")) continue;
            command.setExecutor((sender, ignored, alias, args) -> {
                MiniMessageText.send(sender, "<red>PlayerPoints commands are disabled. Use /gems instead; Gems cannot be transferred.");
                return true;
            });
            command.setTabCompleter((sender, ignored, alias, args) -> List.of());
            disabledAny = true;
        }
        return disabledAny;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        String command = event.getMessage().trim();
        if (!command.startsWith("/")) return;
        String[] parts = command.substring(1).split("\\s+", 2);
        String label = parts[0].toLowerCase(Locale.ROOT);
        if (!BLOCKED_LABELS.contains(label)) return;

        // block every public PlayerPoints command alias (including /points pay) so no rank or OP can transfer Gems. the command alias list is part of the security boundary; a missing /points spelling would be an embarrassingly direct bypass;
        event.setCancelled(true);
        MiniMessageText.send(event.getPlayer(), "<red>PlayerPoints commands are disabled. Use /gems instead; Gems cannot be transferred.");
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onServerCommand(ServerCommandEvent event) {
        String[] parts = event.getCommand().trim().split("\\s+", 3);
        if (parts.length < 2) return;
        String label = parts[0].toLowerCase(Locale.ROOT);
        String subcommand = parts[1].toLowerCase(Locale.ROOT);
        if (!BLOCKED_LABELS.contains(label) || !subcommand.equals("pay")) return;

        // deny direct pay attempts raised through Bukkit's server-command event as an additional transfer-prevention backstop.
        event.setCancelled(true);
        MiniMessageText.send(event.getSender(), "<red>Gems transfers are disabled. Players must use /gems to manage their own balance.");
    }
}

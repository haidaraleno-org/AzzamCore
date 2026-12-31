package azzam.core.tips;


import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Sends one rotating, clickable public command tip to online players every five minutes. */
public final class TipsService {
    private record Tip(String title, String detail, String command, String action) {}

    private static final List<Tip> TIPS = List.of(
            new Tip("Achievements", "Track 250 milestones and claim each reward yourself.", "/achievements", "Open the achievement hall"),
            new Tip("Banking", "Keep savings separate from your spendable cash wallet.", "/bank", "Open your bank"),
            new Tip("Quest journal", "Visit the named NPCs to accept story and repeatable quests.", "/quests", "Open your quest journal"),
            new Tip("Daily rewards", "Check whether today's reward is ready to claim.", "/daily", "View daily rewards"),
            new Tip("Weekly rewards", "A weekly reward is available through the reward command.", "/weekly", "View weekly rewards"),
            new Tip("Gems", "Exchange Rupiah for account-bound Gems and browse rank upgrades.", "/gems", "Open Gems"),
            new Tip("Rank shop", "Compare only the premium upgrades above your current rank.", "/rankshop", "Browse rank upgrades"),
            new Tip("Random travel", "Find a safe random destination inside the world border.", "/rtp", "Try random teleport"),
            new Tip("Server spawn", "Return to the configured server hub.", "/spawn", "Return to spawn"),
            new Tip("Passive mode", "Review your temporary PvP protection options.", "/passive", "Toggle passive mode")
    );

    private final JavaPlugin plugin;

    public TipsService(JavaPlugin plugin) { this.plugin = plugin; }

    public void start() {
        // default interval is exactly five minutes; config can disable tips without a plugin restart. I use the configured schedule instead of firing a tip at every reconnect; nobody wants the server nagging them like a broken toaster.
        long intervalSeconds = Math.max(60L, plugin.getConfig().getLong("tips.interval-seconds", 300L));
        Bukkit.getScheduler().runTaskTimer(plugin, this::broadcastTip, intervalSeconds * 20L, intervalSeconds * 20L);
    }

    private void broadcastTip() {
        if (!plugin.getConfig().getBoolean("tips.enabled", true) || Bukkit.getOnlinePlayers().isEmpty()) return;
        Tip tip = TIPS.get(ThreadLocalRandom.current().nextInt(TIPS.size()));
        Component message = Component.text("✦ ", NamedTextColor.GOLD)
                .append(Component.text("AZZAM TIP", NamedTextColor.YELLOW, TextDecoration.BOLD))
                .append(Component.text("  " + tip.title() + "  ", NamedTextColor.AQUA, TextDecoration.BOLD))
                .append(Component.text(tip.detail() + "  ", NamedTextColor.GRAY))
                .append(Component.text("[" + tip.command() + "]", NamedTextColor.GREEN, TextDecoration.BOLD)
                        .clickEvent(ClickEvent.runCommand(tip.command()))
                        .hoverEvent(HoverEvent.showText(Component.text(tip.action(), NamedTextColor.YELLOW))));
        for (Player player : Bukkit.getOnlinePlayers()) player.sendMessage(message);
    }
}

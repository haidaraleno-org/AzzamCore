package azzam.core.mischief;

// keep MOD+-only prank commands on vanilla-style components and separate fictional names from online targets. the joke stays fictional; I do not let it wander into a real player's UUID.
import net.kyori.adventure.title.Title;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** MOD+ Mischief Protocol: realistic-looking chat/connection effects, with fictional names kept separate from real targets. */
public final class MischiefProtocolService {
    private static final long COOLDOWN_MILLIS = 2_500L;
    private static final Pattern FICTIONAL_USERNAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    // the action catalogue now includes native-looking advancement and private-message illusions. the action catalog may look native, but I keep every message fictional; no actual game state gets forged.
    private static final List<String> ACTIONS = List.of(
            "fakeop", "fakejoin", "fakeleave", "fakedeath", "fakecrash",
            "fakeadvancement", "fakechallenge", "fakechat", "fakewhisper", "fakeactionbar", "scare", "lightning");
    private static final List<String> FICTIONAL_NAMES = List.of("Notch", "Herobrine", "Dinnerbone", "Null", "Steve", "Alex");
    private static final List<String> ADVANCEMENTS = List.of(
            "Stone Age", "Getting an Upgrade", "Acquire Hardware", "Isn't It Iron Pick",
            "We Need to Go Deeper", "Cover Me with Diamonds", "A Terrible Fortress");
    private static final List<String> CHALLENGES = List.of(
            "A Complete Catalogue", "Cover Me in Debris", "How Did We Get Here?");

    private final Map<UUID, Long> nextUseAt = new HashMap<>();

    public void execute(CommandSender sender, String[] args) {
        // the nested root command checks its dedicated permission again so direct dispatch cannot bypass MOD+ access. dispatch checks its own node; I do not trust the root command to be the only way into this method.
        if (sender instanceof Player && !sender.isOp() && !sender.hasPermission("azzamcore.troll")) {
            sender.sendMessage(Component.text("You do not have permission to use the Mischief Protocol.", NamedTextColor.RED));
            return;
        }
        if (args.length == 0) {
            usage(sender);
            return;
        }

        String action = args[0].toLowerCase(Locale.ROOT);
        if (!ACTIONS.contains(action)) {
            sender.sendMessage(Component.text("Unknown prank. Available: " + String.join(", ", ACTIONS) + ".", NamedTextColor.RED));
            return;
        }

        // fake join/leave/death/advancement identities are fictional strings, never resolved as real online players. the fake identity stays plain text; resolving it to a live Player would let a prank fuck with somebody’s real identity.
        if (action.equals("fakejoin") || action.equals("fakeleave")) {
            if (args.length != 2 || !validFictionalName(args[1])) { usageFor(sender, action); return; }
            if (!applyCooldown(sender)) return;
            String name = args[1];
            Bukkit.broadcast(Component.text(name + (action.equals("fakejoin") ? " joined the game." : " left the game."), NamedTextColor.YELLOW));
            success(sender, action, name);
            return;
        }
        if (action.equals("fakedeath")) {
            if ((args.length < 2 || args.length > 3) || !validFictionalName(args[1])
                    || (args.length == 3 && !validFictionalName(args[2]))) { usageFor(sender, action); return; }
            if (!applyCooldown(sender)) return;
            String victim = args[1];
            String killer = args.length == 3 ? args[2] : "Herobrine";
            Bukkit.broadcast(Component.text(victim + " was slain by " + killer + ".", NamedTextColor.YELLOW));
            success(sender, action, victim);
            return;
        }
        if (action.equals("fakeadvancement") || action.equals("fakechallenge")) {
            if (args.length < 3 || !validFictionalName(args[1])) { usageFor(sender, action); return; }
            if (!applyCooldown(sender)) return;
            String name = args[1];
            String advancement = String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length));
            // advancement notices use green advancement titles, while challenge notices use Minecraft's purple challenge styling. challenge and advancement notices keep vanilla’s neutral palette; I am not painting every prank like an alert.
            NamedTextColor titleColor = action.equals("fakechallenge") ? NamedTextColor.DARK_PURPLE : NamedTextColor.GREEN;
            Component notice = Component.text(name, NamedTextColor.YELLOW)
                    .append(Component.text(action.equals("fakechallenge")
                            ? " has completed the challenge " : " has made the advancement ", NamedTextColor.WHITE))
                    .append(Component.text("[", titleColor))
                    .append(Component.text(advancement, titleColor))
                    .append(Component.text("]", titleColor));
            Bukkit.broadcast(notice);
            success(sender, action, name);
            return;
        }

        // fakechat emits a normal-looking vanilla player-chat line under a fictional, validated username. fakechat uses rendered chat text, not the real player pipeline; I refuse to borrow somebody’s identity.
        if (action.equals("fakechat")) {
            if (args.length < 3 || !validFictionalName(args[1])) { usageFor(sender, action); return; }
            if (!applyCooldown(sender)) return;
            String name = args[1];
            String message = String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length));
            Bukkit.broadcast(Component.text("<" + name + "> " + message, NamedTextColor.WHITE));
            success(sender, action, name);
            return;
        }

        if (action.equals("fakewhisper")) {
            if (args.length < 4 || !validFictionalName(args[2])) { usageFor(sender, action); return; }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) { sender.sendMessage(Component.text("That player is not online.", NamedTextColor.RED)); return; }
            if (!applyCooldown(sender)) return;
            String fakeSender = args[2];
            String message = String.join(" ", java.util.Arrays.copyOfRange(args, 3, args.length));
            // render the fake DM in vanilla's muted italic style using plain Components. it is an illusion inside one message, not a second chat channel; I keep the boundary explicit.
            target.sendMessage(Component.text(fakeSender + " whispers to you: " + message, NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, true));
            success(sender, action, target.getName());
            return;
        }

        // fakeactionbar uses Minecraft's real action-bar channel, not a chat line or fabricated GUI. it belongs in the bar, not in chat; faking a second channel would make the prank louder and less believable.
        if (action.equals("fakeactionbar")) {
            if (args.length < 3) { usageFor(sender, action); return; }
            Player actionBarTarget = Bukkit.getPlayerExact(args[1]);
            if (actionBarTarget == null) { sender.sendMessage(Component.text("That player is not online.", NamedTextColor.RED)); return; }
            if (!applyCooldown(sender)) return;
            String message = String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length));
            actionBarTarget.sendActionBar(Component.text(message, NamedTextColor.WHITE));
            success(sender, action, actionBarTarget.getName());
            return;
        }

        if (args.length != 2) { usageFor(sender, action); return; }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage(Component.text("That player is not online.", NamedTextColor.RED));
            return;
        }
        if (!applyCooldown(sender)) return;

        switch (action) {
            // the feedback matches vanilla's neutral-gray server command feedback; no green status text is injected. I am not painting fake feedback green and letting the client imply a real server action happened.
            case "fakeop" -> target.sendMessage(Component.text(
                    "Made " + target.getName() + " a server operator", NamedTextColor.GRAY));
            // use Paper's normal disconnect flow for the genuine vanilla screen. Fake-crash text is untrusted input, not a MiniMessage template; I keep that parser on a short leash.
            // a server plugin cannot force the Minecraft client to open its local crash-report UI; this reproduces a connection failure instead. the client owns its crash-report UI; I can reproduce a disconnect, not reach into somebody’s desktop.
            case "fakecrash" -> target.kick(Component.text(
                    "Internal Exception: java.io.IOException: An existing connection was forcibly closed by the remote host"));
            case "scare" -> {
                target.showTitle(Title.title(
                        Component.text("BEHIND YOU", NamedTextColor.DARK_RED).decorate(TextDecoration.BOLD),
                        Component.text("Don't look away.", NamedTextColor.GRAY),
                        Title.Times.times(Duration.ofMillis(150), Duration.ofMillis(1_800), Duration.ofMillis(350))));
                target.playSound(target.getLocation(), Sound.ENTITY_ENDERMAN_SCREAM, 0.8f, 0.7f);
            }
            case "lightning" -> target.getWorld().strikeLightningEffect(target.getLocation());
            default -> throw new IllegalStateException("Action set and switch are out of sync: " + action);
        }
        // fakeop has no green plugin confirmation; its only visible result is the neutral server-style line sent to the target. the gag should not impersonate a real privilege grant; fake authority is still a bad joke when the UI sells it as fact.
        if (!action.equals("fakeop")) success(sender, action, target.getName());
    }

    // keep cooldown state per service instance and return cleanly when a prank is still on cooldown.
    private boolean applyCooldown(CommandSender sender) {
        if (!(sender instanceof Player actor)) return true;
        long now = System.currentTimeMillis();
        long next = nextUseAt.getOrDefault(actor.getUniqueId(), 0L);
        if (next > now) {
            actor.sendMessage(Component.text("Wait " + Math.max(1L, (next - now + 999L) / 1_000L)
                    + "s before using another prank.", NamedTextColor.RED));
            return false;
        }
        nextUseAt.put(actor.getUniqueId(), now + COOLDOWN_MILLIS);
        nextUseAt.entrySet().removeIf(entry -> entry.getValue() <= now);
        return true;
    }

    private static boolean validFictionalName(String name) {
        return name != null && FICTIONAL_USERNAME.matcher(name).matches();
    }

    private static void usage(CommandSender sender) {
        sender.sendMessage(Component.text("Usage: /azzamcore troll <" + String.join("|", ACTIONS) + "> ...", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text("Fictional names: fakejoin, fakeleave, fakedeath, fakeadvancement, fakechallenge, fakechat. Online targets: fakeop, fakecrash, fakewhisper, fakeactionbar, scare, lightning.", NamedTextColor.GRAY));
    }

    private static void usageFor(CommandSender sender, String action) {
        String usage = switch (action) {
            case "fakeop", "fakecrash", "scare", "lightning" -> "/azzamcore troll " + action + " <online-player>";
            case "fakejoin", "fakeleave" -> "/azzamcore troll " + action + " <fictional-name>";
            case "fakedeath" -> "/azzamcore troll fakedeath <fictional-victim> [fictional-killer]";
            case "fakeadvancement" -> "/azzamcore troll fakeadvancement <fictional-name> <advancement-title>";
            case "fakechallenge" -> "/azzamcore troll fakechallenge <fictional-name> <challenge-title>";
            case "fakechat" -> "/azzamcore troll fakechat <fictional-name> <message>";
            case "fakewhisper" -> "/azzamcore troll fakewhisper <online-player> <fictional-sender> <message>";
            case "fakeactionbar" -> "/azzamcore troll fakeactionbar <online-player> <message>";
            default -> "/azzamcore troll <" + String.join("|", ACTIONS) + ">";
        };
        sender.sendMessage(Component.text("Usage: " + usage, NamedTextColor.YELLOW));
        if (action.startsWith("fake") && !action.equals("fakeop") && !action.equals("fakecrash")
                && !action.equals("fakewhisper") && !action.equals("fakeactionbar")) {
            sender.sendMessage(Component.text("Fictional names must be 1–16 letters, numbers, or underscores.", NamedTextColor.GRAY));
        }
    }

    private static void success(CommandSender sender, String action, String target) {
        sender.sendMessage(Component.text("Mischief Protocol: " + action + " sent to " + target + ".", NamedTextColor.GREEN));
    }

}

package azzam.core.rank;


import azzam.core.util.MiniMessageText;
import azzam.core.voucher.VoucherExpiry;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.model.group.Group;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.types.InheritanceNode;
import net.luckperms.api.node.types.PermissionNode;
import net.luckperms.api.node.types.PrefixNode;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/** Applies temporary LuckPerms muted-parent overlays without replacing a player's actual rank. */
public final class RankMuteService {
    public record Result(boolean success, String message) {}

    private final JavaPlugin plugin;
    private final LuckPerms luckPerms;
    private final RankCatalog catalog;
    private final String maximumPlayerDuration;
    private final Set<UUID> inFlight = ConcurrentHashMap.newKeySet();

    public RankMuteService(JavaPlugin plugin, LuckPerms luckPerms, RankCatalog catalog,
                           String maximumPlayerDuration) {
        this.plugin = plugin;
        this.luckPerms = luckPerms;
        this.catalog = catalog;
        this.maximumPlayerDuration = maximumPlayerDuration;
    }

    // Owner/Co-Owner moderation bypass runs before the temporary MUTED overlay. that order prevents an inherited mute from trapping the people who can remove it; an admin unmute should not require a second admin to fix the first one.
    public boolean hasModerationBypass(Player player) {
        return player.hasPermission("azzamcore.moderation.bypass");
    }

    public boolean isDirectlyMuted(Player player) {
        if (hasModerationBypass(player)) return false;
        User user = luckPerms.getUserManager().getUser(player.getUniqueId());
        return user != null && user.getNodes(NodeType.INHERITANCE).stream()
                .anyMatch(node -> node.getGroupName().equalsIgnoreCase("muted") && !node.hasExpired());
    }

    // expose a human-readable live mute countdown for the chat denial notice. the countdown is presentation only; I refuse to confuse a pretty timer with the permission that actually blocks chat.
    public String remainingTime(Player player) {
        User user = luckPerms.getUserManager().getUser(player.getUniqueId());
        if (user == null) return "unknown";
        return user.getNodes(NodeType.INHERITANCE).stream()
                .filter(node -> node.getGroupName().equalsIgnoreCase("muted") && !node.hasExpired())
                // luckPerms 5.5 exposes getExpiryDuration() as a nullable Duration, not an Optional<Instant>. LuckPerms hands back a nullable Duration; wrapping that in Optional would be fake certainty with extra steps.
                .map(node -> node.getExpiryDuration())
                .filter(java.util.Objects::nonNull)
                .filter(duration -> !duration.isNegative() && !duration.isZero())
                .findFirst().map(RankMuteService::formatRemaining).orElse("less than 1 second");
    }

    private static String formatRemaining(Duration duration) {
        long seconds = Math.max(0L, duration.toSeconds());
        long days = seconds / 86400; seconds %= 86400;
        long hours = seconds / 3600; seconds %= 3600;
        long minutes = seconds / 60; seconds %= 60;
        List<String> parts = new java.util.ArrayList<>();
        if (days > 0) parts.add(days + "d");
        if (hours > 0) parts.add(hours + "h");
        if (minutes > 0) parts.add(minutes + "m");
        if (seconds > 0 || parts.isEmpty()) parts.add(seconds + "s");
        return String.join(" ", parts);
    }

    public String maximumMuteDuration(CommandSender actor) {
        if (actor instanceof Player player) {
            User user = luckPerms.getUserManager().getUser(player.getUniqueId());
            RankCatalog.RankDefinition helper = catalog.get("helper");
            if (user != null && helper != null && highestRankWeight(user, false) <= helper.weight()) {
                return plugin.getConfig().getString("moderation.helper-max-mute-duration", "1h");
            }
        }
        return maximumPlayerDuration;
    }

    public boolean canModerate(Player actor, Player target) {
        if (actor.getUniqueId().equals(target.getUniqueId()) || hasModerationBypass(target)) return false;
        User actorUser = luckPerms.getUserManager().getUser(actor.getUniqueId());
        User targetUser = luckPerms.getUserManager().getUser(target.getUniqueId());
        if (actorUser == null || targetUser == null) return false;
        return RankMutePolicy.mayModerate(false, highestRankWeight(actorUser, false), highestRankWeight(targetUser, true));
    }

    // offline unban checks load the target's LuckPerms profile before allowing a staff member to act. offline targets load through LuckPerms first; guessing from a missing online Player is bogus moderation.
    public CompletableFuture<Boolean> canModerate(java.util.UUID actorId, java.util.UUID targetId) {
        if (actorId.equals(targetId)) return CompletableFuture.completedFuture(false);
        User actorUser = luckPerms.getUserManager().getUser(actorId);
        if (actorUser == null) return CompletableFuture.completedFuture(false);
        return luckPerms.getUserManager().loadUser(targetId).thenApply(targetUser -> {
            boolean targetHasBypass = targetUser.getCachedData().getPermissionData(targetUser.getQueryOptions())
                    .checkPermission("azzamcore.moderation.bypass").asBoolean();
            return !targetHasBypass && RankMutePolicy.mayModerate(false,
                    highestRankWeight(actorUser, false), highestRankWeight(targetUser, true));
        });
    }

    public CompletableFuture<Result> mute(CommandSender actor, Player target, String durationToken, String reason) {
        // fail closed until the standalone MUTED group has the exact permission/weight/prefix setup LPC requires. shipping a mute that only looks right in TAB would be a fucking clown show; block it until the permission state is real.
        if (!isMutedGroupReady()) {
            return completed(false, "The LuckPerms MUTED group is not configured yet. Run /azzamcore rank audit and fix its reported issues first.");
        }
        boolean console = actor instanceof ConsoleCommandSender;
        // the explicit moderation-bypass node protects Owner/Co-Owner from console and player-issued mutes alike. the temporary overlay is removed only after the saved parent state is understood;
        if (hasModerationBypass(target)) {
            return completed(false, "That player has moderation bypass and cannot be muted.");
        }
        if (!(actor instanceof Player) && !console) {
            return completed(false, "Only an in-game staff member or the server console may mute players.");
        }
        Instant now = Instant.now();
        final VoucherExpiry.Parsed requested;
        try {
            requested = VoucherExpiry.parse(durationToken, now);
        } catch (IllegalArgumentException invalidDuration) {
            return completed(false, invalidDuration.getMessage());
        }
        // every MUTED parent must have an expiry so the player's original rank is restored automatically. every temporary overlay needs an expiry, or it becomes permanent furniture.
        if (!RankMutePolicy.acceptsExpiry(requested.permanent(), requested.expiresAt())) {
            return completed(false, "MUTED is a temporary rank overlay; use a finite duration. Permanent mutes are not supported.");
        }
        if (!requested.permanent()) {
            try {
                String maximumDuration = maximumMuteDuration(actor);
                VoucherExpiry.Parsed maximum = VoucherExpiry.parse(maximumDuration, now);
                if (maximum.permanent() || !RankMutePolicy.withinMaximum(requested.expiresAt(), maximum.expiresAt())) {
                    return completed(false, "Your rank may mute players for a maximum of " + maximumDuration + ".");
                }
            } catch (IllegalArgumentException invalidMaximum) {
                return completed(false, "The configured maximum mute duration is invalid. Contact an administrator.");
            }
        }
        if (actor instanceof Player actorPlayer) {
            if (actorPlayer.getUniqueId().equals(target.getUniqueId())) {
                return completed(false, "You cannot mute yourself.");
            }
            User actorUser = luckPerms.getUserManager().getUser(actorPlayer.getUniqueId());
            if (actorUser == null) return completed(false, "Your LuckPerms profile is not loaded. Try again shortly.");
            User targetUser = luckPerms.getUserManager().getUser(target.getUniqueId());
            if (targetUser == null) return completed(false, "The target's LuckPerms profile is not loaded. Try again shortly.");
            if (hasModerationBypass(target)
                    || !RankMutePolicy.mayModerate(false, highestRankWeight(actorUser, false), highestRankWeight(targetUser, true))) {
                return completed(false, "You may only mute players with a lower rank than your own; moderation-bypass ranks are protected.");
            }
        }
        User targetUser = luckPerms.getUserManager().getUser(target.getUniqueId());
        if (targetUser == null) return completed(false, "The target's LuckPerms profile is not loaded. Try again shortly.");
        if (!inFlight.add(target.getUniqueId())) return completed(false, "A moderation update for this player is already being saved.");

        List<InheritanceNode> previous = directMutedNodes(targetUser);
        Duration lifetime = Duration.between(now, requested.expiresAt());
        if (lifetime.isNegative() || lifetime.isZero()) {
            inFlight.remove(target.getUniqueId());
            return completed(false, "The requested mute duration has already expired.");
        }
        InheritanceNode replacement = InheritanceNode.builder("muted").expiry(lifetime).build();
        previous.forEach(targetUser.data()::remove);
        targetUser.data().add(replacement);
        String normalizedReason = normalizeReason(reason);
        String durationLabel = requested.normalized();
        return persistMutation(targetUser, target, actor.getName(), "MUTE", previous, replacement,
                durationLabel + (normalizedReason.isBlank() ? "" : " — " + normalizedReason));
    }

    public CompletableFuture<Result> unmute(CommandSender actor, Player target, String reason) {
        boolean console = actor instanceof ConsoleCommandSender;
        if (!(actor instanceof Player) && !console) {
            return completed(false, "Only an in-game staff member or the server console may unmute players.");
        }
        if (actor instanceof Player actorPlayer) {
            if (actorPlayer.getUniqueId().equals(target.getUniqueId())) {
                return completed(false, "You cannot unmute yourself.");
            }
            User actorUser = luckPerms.getUserManager().getUser(actorPlayer.getUniqueId());
            User targetUser = luckPerms.getUserManager().getUser(target.getUniqueId());
            if (actorUser == null || targetUser == null) {
                return completed(false, "A LuckPerms profile is not loaded. Try again shortly.");
            }
            if (hasModerationBypass(target)
                    || !RankMutePolicy.mayModerate(false, highestRankWeight(actorUser, false), highestRankWeight(targetUser, true))) {
                return completed(false, "You may only unmute players with a lower rank than your own; moderation-bypass ranks are protected.");
            }
        }
        User targetUser = luckPerms.getUserManager().getUser(target.getUniqueId());
        if (targetUser == null) return completed(false, "The target's LuckPerms profile is not loaded. Try again shortly.");
        List<InheritanceNode> previous = directMutedNodes(targetUser);
        if (previous.isEmpty()) return completed(false, "That player does not have a direct MUTED parent.");
        if (!inFlight.add(target.getUniqueId())) return completed(false, "A moderation update for this player is already being saved.");
        previous.forEach(targetUser.data()::remove);
        String normalizedReason = normalizeReason(reason);
        return persistMutation(targetUser, target, actor.getName(), "UNMUTE", previous, null,
                normalizedReason.isBlank() ? "manual removal" : normalizedReason);
    }

    private CompletableFuture<Result> persistMutation(User user, Player target, String actorName, String action,
                                                       List<InheritanceNode> previous, InheritanceNode replacement,
                                                       String auditDetail) {
        CompletableFuture<Result> result = new CompletableFuture<>();
        luckPerms.getUserManager().saveUser(user).whenComplete((ignored, error) -> runOnMain(target.getUniqueId(), result, () -> {
            if (error == null) {
                inFlight.remove(target.getUniqueId());
                String log = action + " target=" + target.getName() + " uuid=" + target.getUniqueId()
                        + " actor=" + actorName + " detail=" + auditDetail;
                plugin.getLogger().info("Moderation: " + log);
                // broadcast only after the temporary LuckPerms parent has been durably saved. I refuse to announce a mute that the permission provider has not actually stored.
                String actionText = action.equals("MUTE") ? "muted" : "unmuted";
                String durationText = action.equals("MUTE") ? auditDetail.split(" — ", 2)[0] : "";
                broadcastModeration(actorName, actionText, target.getName(), durationText);
                result.complete(new Result(true, action.equals("MUTE")
                        ? target.getName() + " is now muted for " + auditDetail + "."
                        : target.getName() + " has been unmuted."));
                return;
            }

            // restore only the previous MUTED parent nodes if LuckPerms persistence fails; all original rank parents stay untouched.
            if (replacement != null) user.data().remove(replacement);
            previous.forEach(user.data()::add);
            plugin.getLogger().log(Level.SEVERE, "Could not save LuckPerms moderation update for " + target.getName()
                    + "; restoring the previous MUTED nodes.", error);
            luckPerms.getUserManager().saveUser(user).whenComplete((rollback, rollbackError) -> runOnMain(target.getUniqueId(), result, () -> {
                inFlight.remove(target.getUniqueId());
                if (rollbackError != null) {
                    plugin.getLogger().log(Level.SEVERE, "Could not persist the rollback for " + target.getName()
                            + ". Inspect LuckPerms user data before further moderation changes.", rollbackError);
                }
                result.complete(new Result(false, "LuckPerms could not save the moderation update. The previous mute state was restored in memory; check the server log."));
            }));
        }));
        return result;
    }

    private void runOnMain(UUID targetId, CompletableFuture<Result> result, Runnable task) {
        try {
            Bukkit.getScheduler().runTask(plugin, task);
        } catch (RuntimeException schedulerFailure) {
            // don't leave a moderation operation permanently marked in-flight if the plugin shuts down during an async save. a stranded lock is how one network hiccup turns into a stupid moderation dead end.
            inFlight.remove(targetId);
            plugin.getLogger().log(Level.SEVERE, "Could not return a LuckPerms moderation callback to the server thread.", schedulerFailure);
            result.complete(new Result(false, "The server shut down while saving this moderation update. Inspect LuckPerms data before retrying."));
        }
    }


    private void broadcastModeration(String actor, String action, String target, String duration) {
        String template = plugin.getConfig().getString("moderation.broadcast-message",
                "<red>%moderator% <gray>has <yellow>%action% <white>%target%<gray>%duration%<gray>.");
        String durationText = duration == null || duration.isBlank() ? "" : " for " + duration;
        String message = template.replace("%moderator%", actor).replace("%action%", action)
                .replace("%target%", target).replace("%duration%", durationText);
        // async-backed mute broadcasts use the same dedicated AzzamSecurity identity as other moderation actions.
        String prefix = plugin.getConfig().getString("messages.action-prefixes.security", "<white>[<white>AzzamSecurity<white>] <reset>");
        Bukkit.broadcast(MiniMessageText.parse(prefix + message));
    }

    private boolean isMutedGroupReady() {
        Group muted = luckPerms.getGroupManager().getGroup("muted");
        if (muted == null) return false;
        RankCatalog.RankDefinition definition = catalog.get("muted");
        if (definition == null || muted.getWeight().orElse(-1) != definition.weight()) return false;
        if (!muted.getNodes(NodeType.INHERITANCE).isEmpty()) return false;
        List<PermissionNode> mutePermissions = muted.getNodes(NodeType.PERMISSION).stream()
                .filter(node -> node.getPermission().equalsIgnoreCase("lpc.muted")).toList();
        boolean permissionReady = mutePermissions.size() == 1 && mutePermissions.get(0).getValue();
        int highestPrefix = muted.getNodes(NodeType.PREFIX).stream()
                .mapToInt(PrefixNode::getPriority).max().orElse(-1);
        // require the same direct LPC permission and prefix priority that the rank audit validates.
        return permissionReady && highestPrefix == definition.prefixPriority();
    }

    private List<InheritanceNode> directMutedNodes(User user) {
        return user.getNodes(NodeType.INHERITANCE).stream()
                .filter(node -> node.getGroupName().equalsIgnoreCase("muted"))
                .toList();
    }

    private int highestRankWeight(User user, boolean treatUnknownAsHigher) {
        // use LuckPerms' effective inherited groups, respecting the player's active context and negated nodes.
        Set<String> groupNames = new HashSet<>();
        Collection<Group> inherited = user.getInheritedGroups(user.getQueryOptions());
        inherited.forEach(group -> groupNames.add(group.getName().toLowerCase(Locale.ROOT)));
        int maximumRegisteredWeight = catalog.ordered().stream().mapToInt(RankCatalog.RankDefinition::weight).max().orElse(13);
        int conservativeUnknownWeight = maximumRegisteredWeight + 1;
        int highest = 0;
        for (String groupName : groupNames) {
            // ignore the MUTED overlay while evaluating the target's underlying staff/rank level. the overlay is the punishment, not the rank ladder; mixing those would be a gross permissions bug.
            if (groupName.equals("muted")) continue;
            RankCatalog.RankDefinition definition = catalog.get(groupName);
            Group group = luckPerms.getGroupManager().getGroup(groupName);
            if (definition == null) {
                // unknown groups never grant the actor extra authority, but protect targets as higher than Owner until classified.
                if (treatUnknownAsHigher) highest = Math.max(highest, conservativeUnknownWeight);
            } else {
                highest = Math.max(highest, group == null ? definition.weight() : group.getWeight().orElse(definition.weight()));
            }
        }
        return highest;
    }

    private static String normalizeReason(String reason) {
        if (reason == null) return "";
        // keep audit entries single-line and bounded to prevent log injection or oversized command reasons.
        String normalized = reason.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').trim().replaceAll(" +", " ");
        return normalized.substring(0, Math.min(180, normalized.length()));
    }

    private static CompletableFuture<Result> completed(boolean success, String message) {
        return CompletableFuture.completedFuture(new Result(success, message));
    }
}

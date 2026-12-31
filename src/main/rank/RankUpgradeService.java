package azzam.core.rank;


import net.luckperms.api.LuckPerms;
import net.luckperms.api.model.group.Group;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.types.InheritanceNode;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import azzam.core.economy.PlayerPointsBridge;
import java.util.logging.Level;

/** Applies voucher rank upgrades without silently lowering a player's current rank. */
public final class RankUpgradeService {
    public record Result(boolean success, boolean safeToRetry, String message) {}

    private static final Set<String> PREMIUM = Set.of("vip", "vipplus", "mvp", "mvpplus", "elite", "mythic");
    private final org.bukkit.plugin.java.JavaPlugin plugin;
    private final LuckPerms luckPerms;
    private final RankCatalog catalog;
    // prevent rapid double-clicks from debiting the same player for overlapping rank purchases.
    private final Set<java.util.UUID> purchasesInFlight = ConcurrentHashMap.newKeySet();

    public RankUpgradeService(org.bukkit.plugin.java.JavaPlugin plugin, LuckPerms luckPerms, RankCatalog catalog) {
        this.plugin = plugin;
        this.luckPerms = luckPerms;
        this.catalog = catalog;
    }


    // show only ranks above the player's current inherited rank so the Gems GUI never advertises a downgrade or a blocked staff-to-premium purchase.
    public List<RankCatalog.RankDefinition> availableOffers(Player player) {
        User user = luckPerms.getUserManager().getUser(player.getUniqueId());
        if (user == null) return List.of();
        int currentWeight = highestRankWeight(user);
        return catalog.ordered().stream()
                .filter(RankCatalog.RankDefinition::purchaseEnabled)
                .filter(rank -> rank.weight() > currentWeight)
                .toList();
    }

    /** Purchases a configured premium rank with Gems; failed LuckPerms saves trigger a Gems refund. */
    public CompletableFuture<Result> purchase(Player player, String requestedRank, PlayerPointsBridge points) {
        String rankId = requestedRank == null ? "" : requestedRank.toLowerCase(Locale.ROOT);
        RankCatalog.RankDefinition offer = catalog.get(rankId);
        if (offer == null || !offer.purchaseEnabled() || !PREMIUM.contains(rankId) || offer.priceGems() < 1) {
            return completed(false, true, "That rank is not available in the Gems rank shop.");
        }
        if (!purchasesInFlight.add(player.getUniqueId())) {
            return completed(false, true, "A rank purchase is already being processed for your account.");
        }
        final int balance;
        try {
            balance = points.balance(player.getUniqueId());
        } catch (ReflectiveOperationException | RuntimeException error) {
            purchasesInFlight.remove(player.getUniqueId());
            return completed(false, true, "Your Gems balance could not be verified. Try again shortly.");
        }
        if (balance < offer.priceGems()) {
            purchasesInFlight.remove(player.getUniqueId());
            return completed(false, true, "You need " + offer.priceGems() + " Gems; your balance is " + balance + ".");
        }
        try {
            if (!points.take(player.getUniqueId(), offer.priceGems())) {
                purchasesInFlight.remove(player.getUniqueId());
                return completed(false, true, "The Gems debit could not be confirmed. No rank was changed.");
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            purchasesInFlight.remove(player.getUniqueId());
            plugin.getLogger().log(Level.SEVERE, "Could not debit Gems for rank purchase " + player.getUniqueId(), error);
            return completed(false, true, "The Gems debit could not be completed. No rank was changed.");
        }

        CompletableFuture<Result> result = new CompletableFuture<>();
        upgrade(player, rankId, false, false).whenComplete((upgradeResult, upgradeError) -> {
            if (upgradeError == null && upgradeResult != null && upgradeResult.success()) {
                result.complete(new Result(true, false, "Purchased " + offer.displayName() + " for " + offer.priceGems() + " Gems. " + upgradeResult.message()));
                purchasesInFlight.remove(player.getUniqueId());
                return;
            }
            try {
                // this local records the actual PlayerPoints result; a failed rank save does not magically make the refund succeed.
                boolean rankRefundActuallyLanded = points.give(player.getUniqueId(), offer.priceGems());
                if (!rankRefundActuallyLanded) {
                    plugin.getLogger().severe("URGENT: failed to refund " + offer.priceGems() + " Gems after rank-save failure for " + player.getUniqueId());
                    result.complete(new Result(false, false, "Rank assignment failed and the Gems refund needs staff reconciliation. Contact staff immediately."));
                } else {
                    String cause = upgradeResult == null ? "LuckPerms rank assignment failed." : upgradeResult.message();
                    result.complete(new Result(false, true, cause + " Your " + offer.priceGems() + " Gems were refunded."));
                }
            } catch (ReflectiveOperationException | RuntimeException refundError) {
                plugin.getLogger().log(Level.SEVERE, "URGENT: Gems refund failed after rank-save failure for " + player.getUniqueId(), refundError);
                result.complete(new Result(false, false, "Rank assignment failed and the Gems refund needs staff reconciliation. Contact staff immediately."));
            } finally {
                purchasesInFlight.remove(player.getUniqueId());
            }
        });
        return result;
    }

    public CompletableFuture<Result> upgrade(Player player, String requestedRank, boolean force, boolean forceWasConsoleIssued) {
        String rankId = requestedRank == null ? "" : requestedRank.toLowerCase(Locale.ROOT);
        if (!PREMIUM.contains(rankId) || catalog.get(rankId) == null) {
            return completed(false, true, "Rank vouchers can only grant VIP through MYTHIC.");
        }
        if (force && !forceWasConsoleIssued) {
            return completed(false, true, "Forced rank vouchers must be issued by the server console.");
        }
        Group destination = luckPerms.getGroupManager().getGroup(rankId);
        if (destination == null) return completed(false, true, "The voucher's destination rank does not exist in LuckPerms yet.");

        User user = luckPerms.getUserManager().getUser(player.getUniqueId());
        if (user == null) return completed(false, true, "Your LuckPerms profile is not loaded. Try again shortly.");

        int currentWeight = highestRankWeight(user);
        int targetWeight = catalog.get(rankId).weight();
        if (!force && currentWeight >= targetWeight) {
            return completed(false, true, "This rank voucher cannot downgrade or reapply your current rank.");
        }
        if (!force && currentWeight > catalog.get("mythic").weight()) {
            return completed(false, true, "Special and staff ranks cannot redeem ordinary premium rank vouchers.");
        }

        List<InheritanceNode> previousRankParents = new ArrayList<>();
        for (InheritanceNode node : user.getNodes(NodeType.INHERITANCE)) {
            String parent = node.getGroupName().toLowerCase(Locale.ROOT);
            // normal vouchers replace only the player's direct MEMBER/premium rank; forced console vouchers may override staff/special ranks but never MUTED.
            if (parent.equals("muted")) continue;
            if (force ? catalog.get(parent) != null : parent.equals("default") || PREMIUM.contains(parent)) {
                previousRankParents.add(node);
            }
        }
        InheritanceNode replacement = InheritanceNode.builder(rankId).build();
        previousRankParents.forEach(user.data()::remove);
        user.data().add(replacement);

        CompletableFuture<Result> result = new CompletableFuture<>();
        luckPerms.getUserManager().saveUser(user).whenComplete((saved, error) -> {
            if (error == null) {
                result.complete(new Result(true, false, "Your rank has been upgraded to " + catalog.get(rankId).displayName() + "."));
                return;
            }

            // restore the exact direct rank parents after a failed LuckPerms save; keep the voucher locked if rollback persistence is also uncertain.
            user.data().remove(replacement);
            previousRankParents.forEach(user.data()::add);
            luckPerms.getUserManager().saveUser(user).whenComplete((rolledBack, rollbackError) -> {
                if (rollbackError != null) {
                    plugin.getLogger().log(Level.SEVERE, "Rank voucher rollback could not be persisted for " + player.getUniqueId(), rollbackError);
                    result.complete(new Result(false, false, "Rank assignment was uncertain and needs staff reconciliation."));
                } else {
                    plugin.getLogger().log(Level.WARNING, "Rank voucher save failed; previous rank was restored for " + player.getUniqueId(), error);
                    result.complete(new Result(false, true, "LuckPerms could not save the rank upgrade. Your previous rank was restored."));
                }
            });
        });
        return result;
    }

    private int highestRankWeight(User user) {
        int highest = catalog.get("default").weight();
        // compare inherited rank weights while ignoring the temporary MUTED presentation overlay.
        for (Group group : user.getInheritedGroups(user.getQueryOptions())) {
            String id = group.getName().toLowerCase(Locale.ROOT);
            if (id.equals("muted")) continue;
            RankCatalog.RankDefinition definition = catalog.get(id);
            if (definition != null) highest = Math.max(highest, group.getWeight().orElse(definition.weight()));
        }
        return highest;
    }

    private static CompletableFuture<Result> completed(boolean success, boolean safeToRetry, String message) {
        return CompletableFuture.completedFuture(new Result(success, safeToRetry, message));
    }
}

package azzam.core.voucher;


import azzam.core.util.UtcTimestampFormatter;
import azzam.core.util.MiniMessageText;
import azzam.core.economy.PlayerPointsBridge;
import azzam.core.economy.VaultBridge;
import azzam.core.rank.RankUpgradeService;
import azzam.core.storage.AtomicYamlStore;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.security.SecureRandom;
import java.time.Instant;
// load reward lore as a typed List<String> before applying text transforms. YAML hands back loosely typed objects; wishful casting is not a schema, and a ClassCastException is a miserable way to greet a player.
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Issues and redeems one-use Rupiah/Gems vouchers with a fail-closed claim journal. */
public final class VoucherService {
    public record IssueResult(String code, String message) {}
    public record RedeemResult(boolean success, String message) {}

    private final JavaPlugin plugin;
    private final VaultBridge economy;
    private final PlayerPointsBridge points;
    // rank vouchers use the same verified LuckPerms upgrade service as future Gems purchases. rank vouchers reuse the direct upgrade service; I am not maintaining a second route with a softer permission gate.
    private final RankUpgradeService rankUpgrades;
    private final AtomicYamlStore store;
    private final SecureRandom random = new SecureRandom();
    private final YamlConfiguration data;

    public VoucherService(JavaPlugin plugin, VaultBridge economy, PlayerPointsBridge points,
                          RankUpgradeService rankUpgrades, AtomicYamlStore store) throws IOException {
        this.plugin = plugin;
        this.economy = economy;
        this.points = points;
        this.rankUpgrades = rankUpgrades;
        this.store = store;
        this.data = store.load();
        warnAboutInterruptedClaims();
    }

    public synchronized IssueResult issue(String type, long amount, String expirySpec, String issuer) {
        String normalizedType = type.toLowerCase(Locale.ROOT);
        if (!normalizedType.equals("rupiah") && !normalizedType.equals("gems")) {
            return new IssueResult(null, "Supported voucher rewards are currently: rupiah, gems.");
        }
        if (amount < 1L || (normalizedType.equals("gems") && amount > Integer.MAX_VALUE)
                || (normalizedType.equals("rupiah") && amount > azzam.core.economy.VaultBridge.MAX_EXACT_INTEGER_AMOUNT)) {
            return new IssueResult(null, "Voucher amount is outside the supported range.");
        }
        Instant issuedAt = Instant.now();
        final VoucherExpiry.Parsed expiry;
        try {
            // parse flexible UTC expiry units and allow permanent vouchers instead of fixed whole-day integers. calendar units stay calendar-based; calling every month thirty days is date-math bullshit, and February will happily prove it.
            expiry = VoucherExpiry.parse(expirySpec, issuedAt);
        } catch (IllegalArgumentException invalidExpiry) {
            return new IssueResult(null, invalidExpiry.getMessage());
        }
        String code = generateUniqueCode();
        String base = "vouchers." + code + ".";
        data.set(base + "type", normalizedType);
        data.set(base + "amount", amount);
        data.set(base + "status", "AVAILABLE");
        data.set(base + "issuer", issuer);
        data.set(base + "issued-at-utc", issuedAt.toString());
        data.set(base + "permanent", expiry.permanent());
        data.set(base + "expiry-spec", expiry.normalized());
        if (expiry.permanent()) {
            data.set(base + "expires-at-utc", null);
        } else {
            data.set(base + "expires-at-utc", expiry.expiresAt().toString());
        }
        try {
            store.save(data);
            log("ISSUED", code + " type=" + normalizedType + " amount=" + amount
                    + " expiry=" + expiry.normalized() + " issuer=" + issuer);
            return new IssueResult(code, "Voucher issued successfully (expiry: " + expiry.normalized() + ").");
        } catch (IOException error) {
            data.set(base, null);
            plugin.getLogger().severe("Could not persist voucher " + code + ": " + error.getMessage());
            return new IssueResult(null, "Voucher could not be saved; no code was issued.");
        }
    }

    public synchronized IssueResult issueRank(String rankId, String expirySpec, String issuer, boolean force) {
        String normalizedRank = rankId == null ? "" : rankId.toLowerCase(Locale.ROOT);
        // rank vouchers cover only the six purchasable premium tiers; staff and special ranks are excluded. staff authority is not gift-shop merchandise, and it certainly does not come wrapped in paper.
        if (!Set.of("vip", "vipplus", "mvp", "mvpplus", "elite", "mythic").contains(normalizedRank)) {
            return new IssueResult(null, "Rank vouchers support VIP, VIP+, MVP, MVP+, ELITE, and MYTHIC only.");
        }
        if (force && !"CONSOLE".equalsIgnoreCase(issuer)) {
            return new IssueResult(null, "Forced rank vouchers may only be issued by the server console.");
        }
        Instant issuedAt = Instant.now();
        final VoucherExpiry.Parsed expiry;
        try {
            expiry = VoucherExpiry.parse(expirySpec, issuedAt);
        } catch (IllegalArgumentException invalidExpiry) {
            return new IssueResult(null, invalidExpiry.getMessage());
        }
        String code = generateUniqueCode();
        String base = "vouchers." + code + ".";
        data.set(base + "type", "rank");
        data.set(base + "rank-id", normalizedRank);
        data.set(base + "force-rank-override", force);
        data.set(base + "status", "AVAILABLE");
        data.set(base + "issuer", issuer);
        data.set(base + "issued-at-utc", issuedAt.toString());
        data.set(base + "permanent", expiry.permanent());
        data.set(base + "expiry-spec", expiry.normalized());
        data.set(base + "expires-at-utc", expiry.permanent() ? null : expiry.expiresAt().toString());
        try {
            store.save(data);
            log("ISSUED", code + " type=rank rank=" + normalizedRank + " force=" + force
                    + " expiry=" + expiry.normalized() + " issuer=" + issuer);
            // console-forced vouchers may replace a higher current tier, so label them as rank overrides. an ordinary upgrade voucher should not look like a staff-only crowbar.
            return new IssueResult(code, (force ? "Forced rank override voucher issued for " : "Rank upgrade voucher issued for ")
                    + normalizedRank.toUpperCase(Locale.ROOT) + " (expiry: " + expiry.normalized() + ").");
        } catch (IOException error) {
            data.set(base, null);
            plugin.getLogger().severe("Could not persist rank voucher " + code + ": " + error.getMessage());
            return new IssueResult(null, "Rank voucher could not be saved; no code was issued.");
        }
    }

    // restrict crate-key vouchers to crate IDs declared in config.yml. the allowlist is the whole boundary; voucher contents are not a command prompt. I keep IDs server-owned so reward data cannot become a command-injection party.
    public synchronized IssueResult issueCrateKey(String keyId, long amount, String expirySpec, String issuer) {
        String normalized = keyId == null ? "" : keyId.toLowerCase(Locale.ROOT);
        String crateId = plugin.getConfig().getString("vouchers.crate-keys." + normalized + ".crate-id", "");
        if (!normalized.matches("[a-z][a-z0-9_-]{0,31}") || crateId.isBlank()
                || !crateId.matches("[A-Za-z0-9_-]{1,48}") || amount < 1 || amount > 64) {
            return new IssueResult(null, "Unknown crate key or amount. Use a configured key ID and 1–64 keys.");
        }
        return issueCatalogReward("crate-key", "crate-id", crateId, amount, expirySpec, issuer);
    }

    // item vouchers reference only the server-owned reward catalogue, never player data or commands. Arbitrary YAML is not a reward definition just because it arrived with a valid-looking code.
    public synchronized IssueResult issueReward(String rewardId, String expirySpec, String issuer) {
        String normalized = rewardId == null ? "" : rewardId.toLowerCase(Locale.ROOT);
        if (!normalized.matches("[a-z][a-z0-9_-]{0,47}")
                || !plugin.getConfig().isConfigurationSection("vouchers.reward-items." + normalized)) {
            return new IssueResult(null, "Unknown reward ID. Use a configured vouchers.reward-items entry.");
        }
        return issueCatalogReward("reward", "reward-id", normalized, 1, expirySpec, issuer);
    }

    // keep the existing vouchers.yml schema additive, storing only a controlled catalog reference for new rewards. A code is reserved before provider calls; I would rather delay a claim than discover the same reward was sold twice.
    private IssueResult issueCatalogReward(String type, String referenceKey, String referenceValue,
                                           long amount, String expirySpec, String issuer) {
        Instant issuedAt = Instant.now();
        final VoucherExpiry.Parsed expiry;
        try { expiry = VoucherExpiry.parse(expirySpec, issuedAt); }
        catch (IllegalArgumentException invalidExpiry) { return new IssueResult(null, invalidExpiry.getMessage()); }
        String code = generateUniqueCode();
        String base = "vouchers." + code + ".";
        data.set(base + "type", type);
        data.set(base + referenceKey, referenceValue);
        data.set(base + "amount", amount);
        data.set(base + "status", "AVAILABLE");
        data.set(base + "issuer", issuer);
        data.set(base + "issued-at-utc", issuedAt.toString());
        data.set(base + "permanent", expiry.permanent());
        data.set(base + "expiry-spec", expiry.normalized());
        data.set(base + "expires-at-utc", expiry.permanent() ? null : expiry.expiresAt().toString());
        try {
            store.save(data);
            log("ISSUED", code + " type=" + type + " " + referenceKey + "=" + referenceValue + " amount=" + amount + " issuer=" + issuer);
            return new IssueResult(code, (type.equals("crate-key") ? "Crate-key" : "Item/reward")
                    + " voucher issued successfully (expiry: " + expiry.normalized() + ").");
        } catch (IOException error) {
            data.set(base, null);
            plugin.getLogger().severe("Could not persist " + type + " voucher " + code + ": " + error.getMessage());
            return new IssueResult(null, "Voucher could not be saved; no code was issued.");
        }
    }

    public CompletableFuture<RedeemResult> redeem(Player player, String suppliedCode) {
        String code = normalizeCode(suppliedCode);
        String base = "vouchers." + code + ".";
        String type;
        long amount;
        String rankId;
        boolean forceRank;
        String crateId;
        String rewardId;
        synchronized (this) {
            if (!data.contains(base + "status")) return CompletableFuture.completedFuture(new RedeemResult(false, "That voucher does not exist."));
            String status = data.getString(base + "status", "");
            if (!status.equals("AVAILABLE")) {
                return CompletableFuture.completedFuture(new RedeemResult(false, "That voucher is not available (status: " + status + ")."));
            }
            String expiry = data.getString(base + "expires-at-utc", "");
            // parse the stored expiry once into a UTC instant; raw YAML text is not a timestamp until validated. I do not trust a date-shaped string to validate itself; malformed expiry data has to fail early.
            Instant parsedVoucherExpiry;
            try {
                parsedVoucherExpiry = expiry.isBlank() ? null : Instant.parse(expiry);
            } catch (java.time.DateTimeException invalidDate) {
                plugin.getLogger().severe("Voucher " + code + " has an invalid expiry timestamp.");
                return CompletableFuture.completedFuture(new RedeemResult(false, "This voucher needs staff review."));
            }
            if (parsedVoucherExpiry != null && !Instant.now().isBefore(parsedVoucherExpiry)) {
                data.set(base + "status", "EXPIRED");
                try { store.save(data); }
                catch (IOException saveError) {
                    // keep expired vouchers blocked in memory when persistence is unavailable. a storage hiccup does not revive an expired bearer code; bringing dead vouchers back would be security bullshit.
                    plugin.getLogger().severe("Voucher " + code + " is expired but its status could not be persisted: " + saveError.getMessage());
                }
                log("EXPIRED", code + " player=" + player.getUniqueId());
                return CompletableFuture.completedFuture(new RedeemResult(false, "That voucher has expired."));
            }

            // reserve every reward type before contacting Vault, PlayerPoints, or LuckPerms so a code cannot be claimed twice. a quiet provider is not a negative answer; deleting the marker on silence is how voucher fuckery turns one timeout into two rewards.
            data.set(base + "status", "CLAIMING");
            data.set(base + "claiming-player-uuid", player.getUniqueId().toString());
            data.set(base + "claim-started-at-utc", Instant.now().toString());
            try {
                store.save(data);
            } catch (IOException error) {
                plugin.getLogger().severe("Voucher " + code + " reservation could not be confirmed; it remains locked: " + error.getMessage());
                return CompletableFuture.completedFuture(new RedeemResult(false, "The voucher reservation could not be confirmed. It is locked for staff review; do not retry it."));
            }
            type = data.getString(base + "type", "");
            amount = data.getLong(base + "amount", 0L);
            rankId = data.getString(base + "rank-id", "");
            forceRank = data.getBoolean(base + "force-rank-override", false);
            crateId = data.getString(base + "crate-id", "");
            rewardId = data.getString(base + "reward-id", "");
        }

        if (type.equals("rank")) {
            if (rankUpgrades == null) {
                return CompletableFuture.completedFuture(finishClaim(code, player, false, true,
                        "Rank vouchers are unavailable because LuckPerms is not connected."));
            }
            // rank vouchers perform a strict upgrade; only a voucher explicitly force-issued by console can override/downgrade. Ordinary redemption cannot downgrade a player; the exceptional authority is written into the voucher at issuance.
            return rankUpgrades.upgrade(player, rankId, forceRank, "CONSOLE".equalsIgnoreCase(voucherIssuer(code)))
                    .handle((upgrade, error) -> {
                        if (error != null) {
                            plugin.getLogger().severe("Rank voucher " + code + " failed ambiguously: " + error.getMessage());
                            return finishClaim(code, player, false, false,
                                    "The rank assignment result is uncertain. Your voucher is locked for staff review.");
                        }
                        return finishClaim(code, player, upgrade.success(), upgrade.safeToRetry(), upgrade.message());
                    });
        }

        // this flag records a confirmed provider grant, not merely that the redeem branch ran; that distinction matters during rollback.
        boolean rewardWasActuallyGranted = false;
        // separate a provider exception from an ordinary false result; both fail, but only one means the API blew up. confusing those outcomes would make the recovery path damn near useless.
        boolean rewardProviderExploded = false;
        try {
            if (type.equals("rupiah")) rewardWasActuallyGranted = economy.deposit(player, amount);
            else if (type.equals("gems")) rewardWasActuallyGranted = points.give(player.getUniqueId(), Math.toIntExact(amount));
            // deliver crate keys through CrazyCrates' virtual-key command using a server-configured crate ID. player-controlled command text never enters this call.
            else if (type.equals("crate-key")) {
                if (!crateId.matches("[A-Za-z0-9_-]{1,48}") || amount < 1 || amount > 64
                        || !org.bukkit.Bukkit.getPluginManager().isPluginEnabled("CrazyCrates")) {
                    rewardWasActuallyGranted = false;
                } else {
                    rewardWasActuallyGranted = org.bukkit.Bukkit.dispatchCommand(org.bukkit.Bukkit.getConsoleSender(),
                            "crazycrates give virtual " + crateId + " " + amount + " " + player.getName() + " -s");
                }
            }
            // materialize reward vouchers only from validated owner-defined item entries. malformed YAML gets rejected; it does not get to improvise a mystery object.
            else if (type.equals("reward")) rewardWasActuallyGranted = giveCatalogReward(player, rewardId);
        } catch (Exception error) {
            plugin.getLogger().severe("Voucher " + code + " reward API failed ambiguously: " + error.getMessage());
            rewardProviderExploded = true;
        }
        if (rewardProviderExploded) {
            log("CLAIM_NEEDS_REVIEW", code + " player=" + player.getUniqueId());
            return CompletableFuture.completedFuture(new RedeemResult(false,
                    "The reward result is uncertain. The voucher is locked for staff review; do not retry it."));
        }
        String rewardLabel = type.equals("crate-key") ? amount + " " + crateId + " key(s)"
                : type.equals("reward") ? rewardId : amount + " " + type;
        return CompletableFuture.completedFuture(finishClaim(code, player, rewardWasActuallyGranted, true,
                rewardWasActuallyGranted ? "Voucher redeemed: " + rewardLabel + "."
                        : "The reward could not be delivered. The voucher was not consumed."));
    }

    private synchronized RedeemResult finishClaim(String code, Player player, boolean success,
                                                   boolean safeToRetry, String message) {
        String base = "vouchers." + code + ".";
        if (!success) {
            if (!safeToRetry) {
                log("CLAIM_NEEDS_REVIEW", code + " player=" + player.getUniqueId());
                return new RedeemResult(false, message);
            }
            // reopen only when the reward provider confirms no grant or the rank service completed a successful rollback. an ambiguous response stays reserved until reconciliation; blind retries are how the same reward gets issued twice and the ledger gets fucked.
            data.set(base + "status", "AVAILABLE");
            data.set(base + "last-failed-at-utc", Instant.now().toString());
            data.set(base + "claiming-player-uuid", null);
            data.set(base + "claim-started-at-utc", null);
            try {
                store.save(data);
            } catch (IOException saveError) {
                data.set(base + "status", "CLAIMING");
                plugin.getLogger().severe("Voucher " + code + " could not be reset after a failed reward; it remains locked for review.");
                return new RedeemResult(false, "The reward failed, but voucher state could not be reset. It is locked for staff review.");
            }
            log("REDEEM_FAILED", code + " player=" + player.getUniqueId());
            return new RedeemResult(false, message);
        }

        data.set(base + "status", "REDEEMED");
        data.set(base + "redeemed-by-uuid", player.getUniqueId().toString());
        data.set(base + "redeemed-by-name", player.getName());
        data.set(base + "redeemed-at-utc", Instant.now().toString());
        try {
            store.save(data);
        } catch (IOException error) {
            plugin.getLogger().severe("Voucher " + code + " reward was delivered but final state could not be saved. It remains locked for manual reconciliation.");
            log("DELIVERED_STATE_SAVE_FAILED", code + " player=" + player.getUniqueId());
            return new RedeemResult(true, message + " The voucher record needs staff reconciliation; keep the code for reference.");
        }
        log("REDEEMED", code + " player=" + player.getUniqueId() + " type=" + data.getString(base + "type")
                + (data.getString(base + "type", "").equals("rank") ? " rank=" + data.getString(base + "rank-id") : " amount=" + data.getLong(base + "amount")));
        return new RedeemResult(true, message);
    }

    // grant catalog items only after checking the full item definition and available inventory capacity. I am not charging a code and then discovering the player has nowhere to put the reward.
    private boolean giveCatalogReward(Player player, String rewardId) {
        if (rewardId == null || !rewardId.matches("[a-z][a-z0-9_-]{0,47}")) return false;
        String path = "vouchers.reward-items." + rewardId;
        String materialName = plugin.getConfig().getString(path + ".material", "");
        org.bukkit.Material material = org.bukkit.Material.matchMaterial(materialName);
        int amount = plugin.getConfig().getInt(path + ".amount", 1);
        if (material == null || material.isAir() || amount < 1 || amount > 64) return false;
        org.bukkit.inventory.ItemStack reward = new org.bukkit.inventory.ItemStack(material, amount);
        org.bukkit.inventory.meta.ItemMeta meta = reward.getItemMeta();
        String displayName = plugin.getConfig().getString(path + ".display-name", "");
        // configured reward item names and lore accept MiniMessage while the shared parser still reads old & codes.
        if (!displayName.isBlank()) meta.displayName(MiniMessageText.parse(displayName));
        List<String> lore = plugin.getConfig().getStringList(path + ".lore");
        if (!lore.isEmpty()) meta.lore(lore.stream().map(MiniMessageText::parse).toList());
        reward.setItemMeta(meta);
        if (!canFit(player.getInventory(), reward)) return false;
        return player.getInventory().addItem(reward).isEmpty();
    }

    private boolean canFit(org.bukkit.inventory.PlayerInventory inventory, org.bukkit.inventory.ItemStack item) {
        int remaining = item.getAmount();
        for (int slot = 0; slot < inventory.getStorageContents().length; slot++) {
            org.bukkit.inventory.ItemStack current = inventory.getItem(slot);
            if (current == null || current.getType().isAir()) remaining -= item.getMaxStackSize();
            else if (current.isSimilar(item)) remaining -= Math.max(0, current.getMaxStackSize() - current.getAmount());
            if (remaining <= 0) return true;
        }
        return false;
    }

    private synchronized String voucherIssuer(String code) {
        return data.getString("vouchers." + code + ".issuer", "");
    }

    public synchronized java.util.List<String> knownCodes(int limit) {
        var section = data.getConfigurationSection("vouchers");
        if (section == null || limit < 1) return java.util.List.of();
        // authorized staff can complete known codes for inspection without exposing them to ordinary players.
        return section.getKeys(false).stream().sorted().limit(limit).toList();
    }

    public synchronized java.util.List<String> claimingCodes(int limit) {
        var section = data.getConfigurationSection("vouchers");
        if (section == null || limit < 1) return java.util.List.of();
        // use the collection-safe helper; ConfigurationSection#getKeys returns a Set, not a Stream.
        return VoucherCodeSuggestions.filter(section.getKeys(false),
                code -> data.getString("vouchers." + code + ".status", "").equals("CLAIMING"), limit);
    }

    public synchronized java.util.List<String> availableCodes(int limit) {
        var section = data.getConfigurationSection("vouchers");
        if (section == null || limit < 1) return java.util.List.of();
        // share bounded collection filtering and expose only available, unexpired codes to authorized managers.
        return VoucherCodeSuggestions.filter(section.getKeys(false), code -> {
            if (!data.getString("vouchers." + code + ".status", "").equals("AVAILABLE")) return false;
            String expiry = data.getString("vouchers." + code + ".expires-at-utc", "");
            if (expiry.isBlank()) return true;
            try { return Instant.now().isBefore(Instant.parse(expiry)); }
            catch (java.time.DateTimeException invalidDate) { return false; }
        }, limit);
    }

    public synchronized String info(String suppliedCode) {
        String code = normalizeCode(suppliedCode);
        String base = "vouchers." + code + ".";
        if (!data.contains(base + "status")) return null;
        // voucher inspection shows a readable UTC expiry instead of the stored ISO T/Z form.
        String expires = data.getBoolean(base + "permanent", false)
                ? "permanent" : UtcTimestampFormatter.formatOrOriginal(data.getString(base + "expires-at-utc", "unknown"));
        String type = data.getString(base + "type", "");
        String reward = switch (type) {
            case "rank" -> ", rank=" + data.getString(base + "rank-id") + ", forced=" + data.getBoolean(base + "force-rank-override", false);
            case "crate-key" -> ", crate=" + data.getString(base + "crate-id") + ", amount=" + data.getLong(base + "amount");
            case "reward" -> ", reward=" + data.getString(base + "reward-id");
            default -> ", amount=" + data.getLong(base + "amount");
        };
        return "code=" + code + ", status=" + data.getString(base + "status")
                + ", type=" + type + reward
                + ", issuer=" + data.getString(base + "issuer")
                + ", expires=" + expires
                + ", claimedBy=" + data.getString(base + "claiming-player-uuid", "not claimed");
    }

    public synchronized boolean revoke(String suppliedCode, String actor) throws IOException {
        String code = normalizeCode(suppliedCode);
        String base = "vouchers." + code + ".";
        if (!data.getString(base + "status", "").equals("AVAILABLE")) return false;
        data.set(base + "status", "REVOKED");
        data.set(base + "revoked-by", actor);
        data.set(base + "revoked-at-utc", Instant.now().toString());
        store.save(data);
        log("REVOKED", code + " actor=" + actor);
        return true;
    }

    public synchronized boolean resolveClaim(String suppliedCode, String resolution, String actor) throws IOException {
        String code = normalizeCode(suppliedCode);
        String base = "vouchers." + code + ".";
        if (!data.getString(base + "status", "").equals("CLAIMING")) return false;
        if (resolution.equalsIgnoreCase("redeemed")) {
            data.set(base + "status", "MANUALLY_MARKED_REDEEMED");
        } else if (resolution.equalsIgnoreCase("available")) {
            // only use this after staff independently verifies that no reward was delivered. an empty chat response is not proof of an empty side effect; check the provider before reopening the code.
            data.set(base + "status", "AVAILABLE");
        } else {
            return false;
        }
        data.set(base + "resolved-by", actor);
        data.set(base + "resolved-at-utc", Instant.now().toString());
        store.save(data);
        log("CLAIM_RESOLVED_" + resolution.toUpperCase(Locale.ROOT), code + " actor=" + actor);
        return true;
    }

    private String generateUniqueCode() {
        int groups = plugin.getConfig().getInt("vouchers.code-groups", 4);
        int chars = plugin.getConfig().getInt("vouchers.code-characters-per-group", 4);
        String code;
        do {
            // generate a purely random code and retry if the persistent voucher ledger already contains it.
            code = VoucherCodeGenerator.generate(random, groups, chars);
        } while (data.contains("vouchers." + code + ".status"));
        return code;
    }

    private String normalizeCode(String supplied) {
        return supplied == null ? "" : supplied.toUpperCase(Locale.ROOT).replace(" ", "").trim();
    }

    private void warnAboutInterruptedClaims() {
        if (data.getConfigurationSection("vouchers") == null) return;
        for (String code : data.getConfigurationSection("vouchers").getKeys(false)) {
            if (data.getString("vouchers." + code + ".status", "").equals("CLAIMING")) {
                plugin.getLogger().warning("Voucher " + code + " has an interrupted claim and is locked pending staff review.");
            }
        }
    }

    private void log(String event, String detail) {
        plugin.getLogger().info("[VOUCHER_" + event + "] " + detail);
        try {
            java.nio.file.Files.writeString(
                    plugin.getDataFolder().toPath().resolve("vouchers.log"),
                    Instant.now() + " UTC " + event + " " + detail + System.lineSeparator(),
                    java.nio.charset.StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND
            );
        } catch (IOException error) {
            plugin.getLogger().severe("Could not append voucher log: " + error.getMessage());
        }
    }
}

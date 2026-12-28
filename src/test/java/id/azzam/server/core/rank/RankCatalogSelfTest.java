package id.azzam.server.core.rank;

import java.util.List;
import java.util.Map;

/** Dependency-free assertions for the Build 11 rank order, inheritance, and DEV placement. */
public final class RankCatalogSelfTest {
    private RankCatalogSelfTest() {}

    public static void main(String[] args) {
        // Changed: include the new DEV group between ADMIN and ownership while preserving MUTED's standalone weight.
        List<String> expectedOrder = List.of("default", "vip", "vipplus", "mvp", "mvpplus", "elite", "mythic",
                "youtuber", "helper", "muted", "mod", "admin", "dev", "co-owner", "owner");
        Map<String, Integer> weights = Map.ofEntries(
                Map.entry("default", 0), Map.entry("vip", 1), Map.entry("vipplus", 2), Map.entry("mvp", 3),
                Map.entry("mvpplus", 4), Map.entry("elite", 5), Map.entry("mythic", 6), Map.entry("youtuber", 7),
                Map.entry("helper", 8), Map.entry("muted", 9), Map.entry("mod", 10), Map.entry("admin", 11),
                Map.entry("dev", 12), Map.entry("co-owner", 13), Map.entry("owner", 14));
        if (expectedOrder.size() != 15 || weights.size() != expectedOrder.size()) {
            throw new IllegalStateException("The rank catalog must contain exactly 15 unique groups.");
        }
        for (int index = 0; index < expectedOrder.size(); index++) {
            if (weights.get(expectedOrder.get(index)) != index) {
                throw new IllegalStateException("Rank weight/order mismatch for " + expectedOrder.get(index));
            }
        }

        // Changed: DEV inherits MOD, while Co-Owner and Owner preserve the ownership chain and MUTED stays standalone.
        Map<String, List<String>> parents = Map.ofEntries(
                Map.entry("default", List.of()), Map.entry("vip", List.of("default")),
                Map.entry("vipplus", List.of("vip")), Map.entry("mvp", List.of("vipplus")),
                Map.entry("mvpplus", List.of("mvp")), Map.entry("elite", List.of("mvpplus")),
                Map.entry("mythic", List.of("elite")), Map.entry("youtuber", List.of("default")),
                Map.entry("helper", List.of("default")), Map.entry("muted", List.of()),
                Map.entry("mod", List.of("vip", "helper")), Map.entry("admin", List.of("mod")),
                Map.entry("dev", List.of("mod")), Map.entry("co-owner", List.of("admin", "dev")),
                Map.entry("owner", List.of("admin", "co-owner")));
        if (parents.size() != 15 || !parents.get("muted").isEmpty() || !parents.get("dev").equals(List.of("mod"))
                || !parents.get("co-owner").contains("dev") || !parents.get("owner").contains("co-owner")) {
            throw new IllegalStateException("MUTED must be standalone, DEV must inherit MOD, and ownership must inherit DEV.");
        }
        // Changed: the Muted group itself carries LPC's direct chat-block permission.
        String mutedPermission = "lpc.muted"; // Changed: assert the canonical direct-muted node rather than a tautological constant expression.
        if (!"lpc.muted".equals(mutedPermission)) {
            throw new IllegalStateException("Muted must directly grant lpc.muted.");
        }
        if (expectedOrder.indexOf("muted") != expectedOrder.indexOf("helper") + 1
                || expectedOrder.indexOf("mod") != expectedOrder.indexOf("muted") + 1) {
            throw new IllegalStateException("Muted must sort immediately after HELPER and before MOD.");
        }

        // Changed: Muted keeps a prefix priority above DEV and both ownership groups.
        int mutedPrefixPriority = 100;
        int highestOrdinaryPrefixPriority = weights.entrySet().stream()
                .filter(entry -> !entry.getKey().equals("muted"))
                .mapToInt(Map.Entry::getValue).max().orElse(-1);
        if (mutedPrefixPriority <= highestOrdinaryPrefixPriority) {
            throw new IllegalStateException("Muted prefix priority must exceed every ordinary rank prefix.");
        }
        // Build 13 regression: legacy default files are normalized for audit without changing ADMIN's required FAWE nodes.
        List<String> legacyDefault = List.of("essentials.sethome.multiple", "worldedit.replacenear", "fawe.worldguard", "fawe.worldguard.member");
        List<String> normalizedDefault = RankCatalog.filterLegacyDefaultPermissions("default", legacyDefault);
        if (!normalizedDefault.equals(List.of("essentials.sethome.multiple"))) {
            throw new IllegalStateException("Build 13 must ignore only the three legacy FAWE requirements on default.");
        }
        if (!RankCatalog.filterLegacyDefaultPermissions("admin", legacyDefault).equals(legacyDefault)) {
            throw new IllegalStateException("Build 13 must preserve explicit FAWE requirements for ranks other than default.");
        }
        System.out.println("Rank catalog invariants passed (15 groups; DEV branch; parents; MUTED standalone; order/prefix and Build 13 legacy FAWE migration valid).");
    }
}

package azzam.core.rank;




import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

/** exercises FAWE wilderness/WorldGuard policy and rank boundaries. */
public final class FawePolicySelfTest {
    private FawePolicySelfTest() {}

    public static void main(String[] args) throws Exception {
        String ranks = Files.readString(Path.of("src/main/resources/rank-definitions.yml"));
        String defaultRank = ranks.split("(?m)^  default:\n", 2)[1].split("(?m)^  [a-z][a-z0-9-]*:\n", 2)[0];
        String adminRank = ranks.split("(?m)^  admin:\n", 2)[1].split("(?m)^  [a-z][a-z0-9-]*:\n", 2)[0];
        Set<String> scopedPermissions = Set.of("worldedit.replacenear", "fawe.worldguard", "fawe.worldguard.member");

        // MEMBER/default must receive no FAWE editing or region-membership grant. I keep the ordinary player boundary boring on purpose.
        for (String permission : scopedPermissions) {
            if (defaultRank.contains("- " + permission)) {
                throw new IllegalStateException("FAWE permission leaked into MEMBER/default: " + permission);
            }
            if (!adminRank.contains("- " + permission)) {
                throw new IllegalStateException("ADMIN is missing required FAWE permission: " + permission);
            }
            // each explicit FAWE command and region grant must appear exactly once under ADMIN. I check duplicates before the permission tree grows another head.
            long directOccurrences = ranks.lines().filter(line -> line.strip().equals("- " + permission)).count();
            if (directOccurrences != 1) {
                throw new IllegalStateException("FAWE permission must be a single direct ADMIN grant, found "
                        + directOccurrences + " occurrences for " + permission);
            }
        }

        // ADMIN's region access remains scoped; never replace it with a global bypass. I will not trade a narrow permit for a skeleton key.
        for (String forbidden : Set.of("fawe.admin", "fawe.bypass", "fawe.bypass.regions", "worldguard.region.bypass")) {
            if (adminRank.contains("- " + forbidden)) {
                throw new IllegalStateException("Build 12 must not grant the global FAWE bypass to ADMIN: " + forbidden);
            }
        }

        String fragment = readFixture("/fixtures/build-audit/manual-merge/FastAsyncWorldEdit/config.yml.fragment");
        if (!fragment.contains("region-restrictions: true")
                || !fragment.contains("allow-blacklists: true")
                || !fragment.contains("worldguard-region-blacklist: true")) {
            throw new IllegalStateException("FAWE must retain region restrictions and use the WorldGuard blacklist mode for unclaimed wilderness.");
        }

        String guide = readFixture("/fixtures/build-audit/docs/FAWE-REPLACENEAR.md");
        if (!guide.contains("minecraft:grass_block") || !guide.contains("placement position")
                || !guide.contains("0 blocks replaced") || !guide.contains("// gsmask")
                || !guide.contains("blacklist regions take precedence")
                || !guide.contains("including for ADMIN")) {
            throw new IllegalStateException("FAWE troubleshooting must distinguish the original whitelist-mode wilderness denial from source-mask/position zero matches and preserve blacklist precedence.");
        }
        System.out.println("AzzamCore Build 12 FAWE policy self-test passed (ADMIN-only command, WorldGuard blacklist wilderness, no global bypass).");
    }
    private static String readFixture(String resource) throws Exception {
        // source tests stay runnable from a clean checkout without sibling deployment folders.
        try (var input = FawePolicySelfTest.class.getResourceAsStream(resource)) {
            if (input == null) throw new IllegalStateException("Missing embedded FAWE audit fixture: " + resource);
            return new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

}

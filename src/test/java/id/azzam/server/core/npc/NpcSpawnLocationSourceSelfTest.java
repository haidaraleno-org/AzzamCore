package id.azzam.server.core.npc;

import java.nio.file.Files;
import java.nio.file.Path;

/** Source contract guarding Bukkit Location mutator usage in NPC placement. */
public final class NpcSpawnLocationSourceSelfTest {
    private NpcSpawnLocationSourceSelfTest() {}

    public static void main(String[] args) throws Exception {
        Path sourcePath = Path.of("src/main/java/id/azzam/server/core/npc/NpcSpawnLocation.java");
        String source = Files.readString(sourcePath);

        // Changed: catch the compile regression where Location#setY (a void mutator) is assigned to Location.
        if (!source.contains("Location raw = origin.clone().add(offset);")
                || !source.contains("raw.setY(baseY + yOffset);")
                || source.contains("origin.clone().add(offset).setY(")) {
            throw new IllegalStateException("NPC spawn location must clone first and call Location#setY separately.");
        }

        System.out.println("NPC spawn-location source self-test passed (void Location#setY is not assigned).");
    }
}

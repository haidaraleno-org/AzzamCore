package azzam.core.npc;


import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** Finds a clear, grounded position near an administrator for a visible NPC spawn. */
public final class NpcSpawnLocation {
    private NpcSpawnLocation() {}

    public static Location inFront(Location origin) {
        if (origin == null || origin.getWorld() == null) return null;
        World world = origin.getWorld();
        Vector forward = origin.getDirection().setY(0);
        if (forward.lengthSquared() < 0.0001) forward = new Vector(0, 0, 1);
        forward.normalize();
        Vector right = new Vector(-forward.getZ(), 0, forward.getX());

        // test several forward and side positions plus adjacent Y levels; facing a wall no longer blocks every NPC placement.
        List<Vector> offsets = new ArrayList<>();
        for (double distance : new double[]{1.5, 2.5, 3.5, 4.5}) {
            offsets.add(forward.clone().multiply(distance));
            offsets.add(forward.clone().multiply(distance).add(right.clone().multiply(1.5)));
            offsets.add(forward.clone().multiply(distance).subtract(right.clone().multiply(1.5)));
        }
        offsets.add(right.clone().multiply(1.5));
        offsets.add(right.clone().multiply(-1.5));
        int baseY = origin.getBlockY();
        for (Vector offset : offsets) {
            for (int yOffset : new int[]{0, 1, -1, -2}) {
                // bukkit Location#setY returns void, so mutate the cloned location in a separate statement. if the packet library vanishes, the NPC should remain useful rather than taking the whole feature down with it.
                Location raw = origin.clone().add(offset);
                raw.setY(baseY + yOffset);
                Block feet = raw.getBlock();
                Block head = feet.getRelative(0, 1, 0);
                Block ground = feet.getRelative(0, -1, 0);
                Location centered = new Location(world, feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5,
                        origin.getYaw(), 0.0f);
                if (!world.getWorldBorder().isInside(centered)) continue;
                if (!feet.isPassable() || !head.isPassable() || feet.isLiquid() || head.isLiquid()) continue;
                if (!ground.getType().isSolid() || isHazard(ground.getType())) continue;
                return centered;
            }
        }
        return null;
    }

    private static boolean isHazard(Material material) {
        // avoid spawning villagers on damaging or fire-producing floor blocks.
        return switch (material) {
            case MAGMA_BLOCK, CACTUS, CAMPFIRE, SOUL_CAMPFIRE, FIRE, SOUL_FIRE,
                    LAVA, SOUL_SAND, WITHER_ROSE, SWEET_BERRY_BUSH -> true;
            default -> false;
        };
    }
}

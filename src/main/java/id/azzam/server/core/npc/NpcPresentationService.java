package id.azzam.server.core.npc;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Shared protection and optional per-viewer head rotation for every AzzamCore villager NPC. */
public final class NpcPresentationService implements Listener {
    private static final double VIEW_DISTANCE_SQUARED = 20.0 * 20.0;

    private final JavaPlugin plugin;
    private final NamespacedKey bankNpcKey;
    private final NamespacedKey questNpcKey;
    private final Map<UUID, Set<UUID>> previousViewers = new HashMap<>();
    private PacketAccess packetAccess;
    private boolean packetWarningLogged;

    public NpcPresentationService(JavaPlugin plugin) {
        this.plugin = plugin;
        this.bankNpcKey = new NamespacedKey(plugin, "bank-account-npc");
        this.questNpcKey = new NamespacedKey(plugin, "quest-npc-id");
    }

    /** Changed: keep the model, collision, pickup, and damage flags defensive even before event protection runs. */
    public static void configure(Villager villager) {
        villager.setAI(false);
        villager.setAware(false);
        villager.setInvulnerable(true);
        villager.setSilent(true);
        villager.setCollidable(false);
        villager.setCanPickupItems(false);
        villager.setPersistent(true);
        // Changed: keep AzzamCore NPCs out of LetMeDespawn's cleanup sweep and prevent distance-based removal.
        villager.setRemoveWhenFarAway(false);
        villager.addScoreboardTag("letmedespawn.ignore");
    }

    public void start() {
        // Changed: packet-based head rotation is isolated to each recipient; it never changes the entity's server-side yaw.
        if (Bukkit.getPluginManager().isPluginEnabled("ProtocolLib")) {
            try {
                packetAccess = PacketAccess.load();
                Bukkit.getScheduler().runTaskTimer(plugin, this::updateViewerRotations, 10L, 5L);
                plugin.getLogger().info("Per-player NPC head tracking enabled through ProtocolLib.");
            } catch (ReflectiveOperationException | LinkageError error) {
                logPacketWarning("ProtocolLib is present but its packet API is incompatible; per-player NPC head tracking is disabled.", error);
            }
        } else {
            plugin.getLogger().info("ProtocolLib is not installed; NPCs remain protected, but per-player head tracking is unavailable.");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onNpcDamage(EntityDamageEvent event) {
        if (!isAzzamNpc(event.getEntity())) return;
        // Changed: cancel every Bukkit damage cause (including indirect and environmental damage), not just ordinary attacks.
        event.setCancelled(true);
        event.setDamage(0.0);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onNpcCombust(EntityCombustEvent event) {
        if (isAzzamNpc(event.getEntity())) event.setCancelled(true);
    }

    private boolean isAzzamNpc(Entity entity) {
        if (!(entity instanceof Villager villager)) return false;
        return villager.getPersistentDataContainer().has(bankNpcKey, PersistentDataType.STRING)
                || villager.getPersistentDataContainer().has(questNpcKey, PersistentDataType.STRING);
    }

    private void updateViewerRotations() {
        if (packetAccess == null) return;
        Map<UUID, Set<UUID>> currentViewers = new HashMap<>();
        for (var world : Bukkit.getWorlds()) {
            for (Villager npc : world.getEntitiesByClass(Villager.class)) {
                if (!isAzzamNpc(npc) || !npc.isValid()) continue;
                Set<UUID> viewers = new HashSet<>();
                for (Player player : world.getPlayers()) {
                    if (!player.isOnline() || player.getLocation().distanceSquared(npc.getLocation()) > VIEW_DISTANCE_SQUARED) continue;
                    viewers.add(player.getUniqueId());
                    sendHeadYaw(player, npc, yawTo(npc, player));
                }
                currentViewers.put(npc.getUniqueId(), viewers);
            }
        }

        // Changed: restore the normal entity head angle for clients that have moved out of range or changed worlds.
        for (Map.Entry<UUID, Set<UUID>> prior : previousViewers.entrySet()) {
            Set<UUID> now = currentViewers.getOrDefault(prior.getKey(), Set.of());
            for (UUID viewerId : prior.getValue()) {
                if (now.contains(viewerId)) continue;
                Player viewer = Bukkit.getPlayer(viewerId);
                Entity entity = findNpc(prior.getKey());
                if (viewer != null && entity instanceof Villager villager && viewer.getWorld().equals(villager.getWorld())) {
                    sendHeadYaw(viewer, villager, villager.getLocation().getYaw());
                }
            }
        }
        previousViewers.clear();
        previousViewers.putAll(currentViewers);
    }

    private Entity findNpc(UUID entityId) {
        for (var world : Bukkit.getWorlds()) {
            for (Villager villager : world.getEntitiesByClass(Villager.class)) {
                if (villager.getUniqueId().equals(entityId)) return villager;
            }
        }
        return null;
    }

    private void sendHeadYaw(Player player, Villager npc, float yaw) {
        if (packetAccess == null) return;
        try {
            packetAccess.send(player, npc.getEntityId(), yaw);
        } catch (ReflectiveOperationException | RuntimeException error) {
            logPacketWarning("ProtocolLib rejected an NPC head-rotation packet; per-player head tracking has been disabled.", error);
            packetAccess = null;
        }
    }

    private static float yawTo(Villager npc, Player player) {
        double dx = player.getEyeLocation().getX() - npc.getEyeLocation().getX();
        double dz = player.getEyeLocation().getZ() - npc.getEyeLocation().getZ();
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    private void logPacketWarning(String message, Throwable error) {
        if (packetWarningLogged) return;
        packetWarningLogged = true;
        plugin.getLogger().warning(message + " Details: " + error.getMessage());
    }

    /** Reflection keeps ProtocolLib optional and avoids a hard dependency on a packet library version. */
    private record PacketAccess(Object manager, Object packetType, Method createPacket,
                                Method sendServerPacket, Class<?> packetContainerType) {
        private static PacketAccess load() throws ReflectiveOperationException {
            ClassLoader loader = NpcPresentationService.class.getClassLoader();
            Class<?> library = Class.forName("com.comphenix.protocol.ProtocolLibrary", true, loader);
            Class<?> packetTypeClass = Class.forName("com.comphenix.protocol.PacketType", true, loader);
            Class<?> serverPackets = Class.forName("com.comphenix.protocol.PacketType$Play$Server", true, loader);
            Class<?> managerClass = Class.forName("com.comphenix.protocol.ProtocolManager", true, loader);
            Class<?> packetContainer = Class.forName("com.comphenix.protocol.events.PacketContainer", true, loader);
            Object manager = library.getMethod("getProtocolManager").invoke(null);
            Object packetType = serverPackets.getField("ENTITY_HEAD_ROTATION").get(null);
            Method create = managerClass.getMethod("createPacket", packetTypeClass);
            Method send = managerClass.getMethod("sendServerPacket", Player.class, packetContainer);
            return new PacketAccess(manager, packetType, create, send, packetContainer);
        }

        private void send(Player player, int entityId, float yaw) throws ReflectiveOperationException {
            Object packet = createPacket.invoke(manager, packetType);
            Object integers = packetContainerType.getMethod("getIntegers").invoke(packet);
            Object bytes = packetContainerType.getMethod("getBytes").invoke(packet);
            integers.getClass().getMethod("write", int.class, Object.class).invoke(integers, 0, entityId);
            int encodedYaw = Math.floorMod(Math.round(yaw * 256.0f / 360.0f), 256);
            bytes.getClass().getMethod("write", int.class, Object.class).invoke(bytes, 0, (byte) encodedYaw);
            sendServerPacket.invoke(manager, player, packet);
        }
    }
}

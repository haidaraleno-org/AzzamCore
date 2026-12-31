package azzam.core.npc;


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

/** Shared protection and optional per-viewer head/eye tracking for every AzzamCore villager NPC. */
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

    /** keep the model, collision, pickup, and damage flags defensive even before event protection runs. */
    public static void configure(Villager villager) {
        villager.setAI(false);
        villager.setAware(false);
        villager.setInvulnerable(true);
        villager.setSilent(true);
        villager.setCollidable(false);
        villager.setCanPickupItems(false);
        villager.setPersistent(true);
        // keep AzzamCore NPCs out of LetMeDespawn's cleanup sweep and prevent distance-based removal. the persisted placement owns this NPC's lifecycle; generic distance cleanup can go bother an entity it actually owns.
        villager.setRemoveWhenFarAway(false);
        villager.addScoreboardTag("letmedespawn.ignore");
    }

    public void start() {
        // packet-based head rotation is isolated to each recipient; it never changes the entity's server-side yaw. each viewer gets a separate rotation packet; the world entity stays still, and I want it that way.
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
        // cancel every Bukkit damage cause (including indirect and environmental damage), not just ordinary attacks. environmental damage is blocked too; lava does not get a special exemption just because it is inconvenient. I would rather have an immortal NPC than a Banker who randomly melts.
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
                    sendViewRotation(player, npc, lookAt(npc, player));
                }
                currentViewers.put(npc.getUniqueId(), viewers);
            }
        }

        // restore the normal head angle for each client leaving range or changing worlds. packet state is per viewer; I reset each one instead of trusting a stale pose.
        for (Map.Entry<UUID, Set<UUID>> prior : previousViewers.entrySet()) {
            Set<UUID> now = currentViewers.getOrDefault(prior.getKey(), Set.of());
            for (UUID viewerId : prior.getValue()) {
                if (now.contains(viewerId)) continue;
                Player viewer = Bukkit.getPlayer(viewerId);
                Entity entity = findNpc(prior.getKey());
                if (viewer != null && entity instanceof Villager villager && viewer.getWorld().equals(villager.getWorld())) {
                    // send the villager's current body yaw/pitch as this viewer's reset angle. I restore the real pose, not the last packet we sent.
                    sendViewRotation(viewer, villager, new float[]{villager.getLocation().getYaw(), villager.getLocation().getPitch()});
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

    private void sendViewRotation(Player player, Villager npc, float[] yawPitch) {
        if (packetAccess == null) return;
        try {
            packetAccess.send(player, npc.getEntityId(), npc.getLocation().getYaw(), yawPitch[0], yawPitch[1]);
        } catch (ReflectiveOperationException | RuntimeException error) {
            logPacketWarning("ProtocolLib rejected an NPC look packet; per-viewer head tracking has been disabled.", error);
            packetAccess = null;
        }
    }

    // aim at the player's eye position, not their feet, so the NPC's visible look target is the player's head. eye position beats ankle position; the eye point keeps the pose readable; ankle-gazing is a rather silly look for a banker.
    private static float[] lookAt(Villager npc, Player player) {
        // name the eye vector explicitly; the geometry compares eye-to-eye, not feet-to-feet. the distinction is small on paper and spectacularly wrong on a tall NPC.
        var npcEyeVector = npc.getEyeLocation().toVector();
        var target = player.getEyeLocation().toVector();
        // this vector points from the NPC eye to the player eye; the name documents the local geometry. pitch is sent per viewer while body yaw stays fixed; presentation packets must not rewrite world state.
        var headAimVector = target.subtract(npcEyeVector);
        double horizontal = Math.sqrt(headAimVector.getX() * headAimVector.getX() + headAimVector.getZ() * headAimVector.getZ());
        float yaw = (float) Math.toDegrees(Math.atan2(-headAimVector.getX(), headAimVector.getZ()));
        float pitch = (float) -Math.toDegrees(Math.atan2(headAimVector.getY(), horizontal));
        return new float[]{yaw, pitch};
    }

    private void logPacketWarning(String message, Throwable error) {
        if (packetWarningLogged) return;
        packetWarningLogged = true;
        plugin.getLogger().warning(message + " Details: " + error.getMessage());
    }

    /** Reflection keeps ProtocolLib optional and avoids a hard dependency on a packet library version. */
    private record PacketAccess(Object manager, Object headPacketType, Object lookPacketType, Method createPacket,
                                Method sendServerPacket, Class<?> packetContainerType) {
        private static PacketAccess load() throws ReflectiveOperationException {
            ClassLoader loader = NpcPresentationService.class.getClassLoader();
            Class<?> library = Class.forName("com.comphenix.protocol.ProtocolLibrary", true, loader);
            Class<?> packetTypeClass = Class.forName("com.comphenix.protocol.PacketType", true, loader);
            Class<?> serverPackets = Class.forName("com.comphenix.protocol.PacketType$Play$Server", true, loader);
            Class<?> managerClass = Class.forName("com.comphenix.protocol.ProtocolManager", true, loader);
            Class<?> packetContainer = Class.forName("com.comphenix.protocol.events.PacketContainer", true, loader);
            Object manager = library.getMethod("getProtocolManager").invoke(null);
            Object headPacketType = serverPackets.getField("ENTITY_HEAD_ROTATION").get(null);
            Object lookPacketType = serverPackets.getField("ENTITY_LOOK").get(null);
            Method create = managerClass.getMethod("createPacket", packetTypeClass);
            Method send = managerClass.getMethod("sendServerPacket", Player.class, packetContainer);
            return new PacketAccess(manager, headPacketType, lookPacketType, create, send, packetContainer);
        }

        private void send(Player player, int entityId, float bodyYaw, float headYaw, float pitch) throws ReflectiveOperationException {
            // the per-viewer ENTITY_LOOK packet supplies pitch while retaining the NPC's original body yaw. geometry is fussy here; aiming at the feet makes the Banker look profoundly inattentive.
            Object lookPacket = createPacket.invoke(manager, lookPacketType);
            Object lookIntegers = packetContainerType.getMethod("getIntegers").invoke(lookPacket);
            Object lookBytes = packetContainerType.getMethod("getBytes").invoke(lookPacket);
            Object lookBooleans = packetContainerType.getMethod("getBooleans").invoke(lookPacket);
            lookIntegers.getClass().getMethod("write", int.class, Object.class).invoke(lookIntegers, 0, entityId);
            lookBytes.getClass().getMethod("write", int.class, Object.class).invoke(lookBytes, 0, encodeAngle(bodyYaw));
            lookBytes.getClass().getMethod("write", int.class, Object.class).invoke(lookBytes, 1, encodeAngle(pitch));
            lookBooleans.getClass().getMethod("write", int.class, Object.class).invoke(lookBooleans, 0, false);
            sendServerPacket.invoke(manager, player, lookPacket);

            // keep head yaw separate from body yaw, preserving per-viewer-only head turning. I am not rotating the world entity just to make one client look at the player.
            Object headPacket = createPacket.invoke(manager, headPacketType);
            Object headIntegers = packetContainerType.getMethod("getIntegers").invoke(headPacket);
            Object headBytes = packetContainerType.getMethod("getBytes").invoke(headPacket);
            headIntegers.getClass().getMethod("write", int.class, Object.class).invoke(headIntegers, 0, entityId);
            headBytes.getClass().getMethod("write", int.class, Object.class).invoke(headBytes, 0, encodeAngle(headYaw));
            sendServerPacket.invoke(manager, player, headPacket);
        }

        private static byte encodeAngle(float angle) {
            return (byte) Math.floorMod(Math.round(angle * 256.0f / 360.0f), 256);
        }
    }
}

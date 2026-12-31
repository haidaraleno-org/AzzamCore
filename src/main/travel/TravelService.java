package azzam.core.travel;


import azzam.core.util.MiniMessageText;
import azzam.core.storage.AtomicYamlStore;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.UUID;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.event.player.PlayerQuitEvent;

/** Public spawn/RTP travel plus rank-based spawn-only and unrestricted flight. */
public final class TravelService implements Listener {
    private final JavaPlugin plugin;
    private final AtomicYamlStore store;
    // preserve pre-existing flight state so cleanup never strips Creative/Spectator or another plugin's flight. I return borrowed flags exactly as found; this service does not own somebody else's wings.
    private final Map<UUID, FlightState> flightPlayers = new ConcurrentHashMap<>();

    private record FlightState(boolean allowFlight, boolean flying) {}

    public TravelService(JavaPlugin plugin, AtomicYamlStore store) {
        this.plugin = plugin;
        this.store = store;
    }

    public boolean spawn(Player player) {
        String worldName = plugin.getConfig().getString("travel.spawn-world", "world");
        World world = Bukkit.getWorld(worldName);
        if (world == null) return false;
        Location location = new Location(world,
                plugin.getConfig().getDouble("travel.spawn.x", 0.5),
                plugin.getConfig().getDouble("travel.spawn.y", 72.0),
                plugin.getConfig().getDouble("travel.spawn.z", 0.5),
                (float) plugin.getConfig().getDouble("travel.spawn.yaw", 0.0),
                (float) plugin.getConfig().getDouble("travel.spawn.pitch", 0.0));
        return player.teleport(location);
    }

    public String randomTeleport(Player player) {
        long cooldown = Math.max(0L, plugin.getConfig().getLong("travel.rtp-cooldown-seconds", 300L));
        try {
            YamlConfiguration data = store.load();
            String key = "rtp." + player.getUniqueId() + ".last-at";
            long now = System.currentTimeMillis();
            long last = data.getLong(key, 0L);
            long remaining = cooldown - Math.max(0L, (now - last) / 1000L);
            if (remaining > 0) return "RTP is on cooldown for another " + remaining + " seconds.";

            String worldName = plugin.getConfig().getString("travel.rtp-world", plugin.getConfig().getString("travel.spawn-world", "world"));
            World world = Bukkit.getWorld(worldName);
            if (world == null) return "The RTP world is not loaded.";
            var border = world.getWorldBorder();
            double radius = Math.max(1.0, border.getSize() / 2.0 - 8.0);
            double centerX = border.getCenter().getX();
            double centerZ = border.getCenter().getZ();
            for (int attempt = 0; attempt < 64; attempt++) {
                int x = (int) Math.floor(centerX + ThreadLocalRandom.current().nextDouble(-radius, radius));
                int z = (int) Math.floor(centerZ + ThreadLocalRandom.current().nextDouble(-radius, radius));
                int y = world.getHighestBlockYAt(x, z);
                Block ground = world.getBlockAt(x, y, z);
                if (!safeGround(ground) || !world.getBlockAt(x, y + 1, z).isPassable()
                        || !world.getBlockAt(x, y + 2, z).isPassable()) continue;
                Location destination = new Location(world, x + 0.5, y + 1, z + 0.5, player.getLocation().getYaw(), player.getLocation().getPitch());
                if (!border.isInside(destination)) continue;
                if (!player.teleport(destination)) return "RTP could not complete.";
                data.set(key, now);
                store.save(data);
                return "Teleported to a random safe location. RTP cooldown: 5 minutes.";
            }
            return "No safe RTP location was found. Try again in a moment.";
        } catch (IOException error) {
            plugin.getLogger().severe("RTP state could not be read or saved: " + error.getMessage());
            return "RTP is temporarily unavailable. Contact staff.";
        }
    }

    public String toggleFly(Player player) {
        // MOD+ bypass the spawn rectangle; VIP+ keep the existing spawn-only flight permission. the staff exception does not leak sideways into premium rank benefits.
        boolean unrestricted = player.hasPermission("azzamcore.fly.unrestricted");
        if (!player.hasPermission("azzamcore.fly") && !unrestricted) return "Flight is available from VIP+ onward.";
        if (!unrestricted && !insideFlyRegion(player.getLocation())) return "Your rank can only use flight inside the spawn flight area.";
        FlightState previous = flightPlayers.remove(player.getUniqueId());
        if (previous != null) {
            // restore the exact allowFlight/flying flags captured before AzzamCore enabled flight. those flags belong to the player or the plugin that granted them; cleanup is not a confiscation order.
            restoreFlight(player, previous);
            return "Flight disabled.";
        }
        flightPlayers.put(player.getUniqueId(), new FlightState(player.getAllowFlight(), player.isFlying()));
        player.setAllowFlight(true);
        player.setFlying(true);
        return unrestricted ? "Unrestricted flight enabled." : "Spawn flight enabled.";
    }

    // gate speed settings independently so VIP+ can fly at default speed but only MOD+ can change it. The flight privilege and the speed dial are separate permissions; I am not serving permission soup.
    public String currentFlySpeed(Player player) {
        if (!player.hasPermission("azzamcore.fly.speed")) return "Changing fly speed is available to MOD and above only.";
        return "Your fly speed is " + FlySpeedMath.fromBukkitSpeed(player.getFlySpeed()) + "/10. Use /fly speed <1-10|reset>.";
    }

    // map the familiar 1-10 speed scale to Bukkit's supported fly speed and keep the command self-only. malformed input stays rejected; I am not letting one typo invent a new flight mode.
    public String setFlySpeed(Player player, String requestedLevel) {
        if (!player.hasPermission("azzamcore.fly.speed")) return "Changing fly speed is available to MOD and above only.";
        try {
            int level = FlySpeedMath.parseLevel(requestedLevel);
            player.setFlySpeed(FlySpeedMath.toBukkitSpeed(level));
            return "Fly speed set to " + level + "/10 (" + (level * 10) + "%).";
        } catch (IllegalArgumentException error) {
            return error.getMessage() + " Usage: /fly speed <1-10|reset>.";
        }
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (event.getTo() == null || !flightPlayers.containsKey(player.getUniqueId())) return;
        if (event.getFrom().getBlockX() == event.getTo().getBlockX()
                && event.getFrom().getBlockZ() == event.getTo().getBlockZ()
                && event.getFrom().getWorld().equals(event.getTo().getWorld())) return;
        // MOD+ may cross world and spawn boundaries; VIP+ flight remains limited to the configured region. staff bypass and premium flight are separate permissions, not one large bowl of rank soup.
        if (player.hasPermission("azzamcore.fly.unrestricted")) return;
        boolean stillPermitted = player.hasPermission("azzamcore.fly");
        boolean stillInsideRegion = insideFlyRegion(event.getTo());
        if (!stillInsideRegion || !stillPermitted) {
            // revoke only the spawn flight AzzamCore granted when the player leaves the area or loses permission. another plugin's flight is not mine to confiscate; that would be nasty cruft.
            FlightState previous = flightPlayers.remove(player.getUniqueId());
            if (previous != null) restoreFlight(player, previous);
            MiniMessageText.send(player, "<white>[AzzamInfo] <gray>Flight was disabled because you left the spawn area or lost its rank permission.");
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        // discard AzzamCore's temporary spawn-flight state on disconnect so it cannot be carried beyond the region on rejoin. a reconnect must not become a free pass through the boundary.
        FlightState previous = flightPlayers.remove(event.getPlayer().getUniqueId());
        if (previous != null) restoreFlight(event.getPlayer(), previous);
    }

    // restore the prior flight flags instead of blindly revoking flight that another game mode/plugin already granted.
    private static void restoreFlight(Player player, FlightState previous) {
        player.setAllowFlight(previous.allowFlight());
        player.setFlying(previous.allowFlight() && previous.flying());
    }

    private boolean insideFlyRegion(Location location) {
        String spawnWorld = plugin.getConfig().getString("travel.spawn-world", "world");
        if (location.getWorld() == null || !location.getWorld().getName().equalsIgnoreCase(spawnWorld)) return false;
        int minX = plugin.getConfig().getInt("travel.fly-region.min-x", -32);
        int maxX = plugin.getConfig().getInt("travel.fly-region.max-x", 32);
        int minZ = plugin.getConfig().getInt("travel.fly-region.min-z", -32);
        int maxZ = plugin.getConfig().getInt("travel.fly-region.max-z", 32);
        return location.getBlockX() >= minX && location.getBlockX() <= maxX
                && location.getBlockZ() >= minZ && location.getBlockZ() <= maxZ;
    }

    private static boolean safeGround(Block block) {
        Material type = block.getType();
        return block.getType().isSolid() && type != Material.MAGMA_BLOCK && type != Material.CACTUS
                && type != Material.CAMPFIRE && type != Material.SOUL_CAMPFIRE
                && type != Material.FIRE && type != Material.SOUL_FIRE
                && type != Material.LAVA && type != Material.WATER;
    }
}

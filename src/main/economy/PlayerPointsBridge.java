package azzam.core.economy;


import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * calls PlayerPoints 3.3.5 through its public API and leaves its Vault hook disabled.
 */
public final class PlayerPointsBridge {
    private final Object api;

    private PlayerPointsBridge(Object api) {
        this.api = api;
    }

    public static PlayerPointsBridge connect() throws ReflectiveOperationException {
        Plugin plugin = Bukkit.getPluginManager().getPlugin("PlayerPoints");
        if (plugin == null || !plugin.isEnabled()) {
            throw new IllegalStateException("PlayerPoints is not enabled.");
        }
        // require the exact PlayerPoints version documented for this release rather than silently accepting an untested API revision. I would rather reject an unknown build than turn release day into API archaeology.
        String installedVersion = plugin.getDescription().getVersion();
        if (!"3.3.5".equals(installedVersion)) {
            throw new IllegalStateException("AzzamCore requires PlayerPoints 3.3.5 (Modrinth version Jgohk2ua); found " + installedVersion + ".");
        }
        // use PlayerPoints' API instead of executing /points as console. I want one debit and one auditable result, not a command impersonating a transaction record.
        Object api = plugin.getClass().getMethod("getAPI").invoke(plugin);
        if (api == null) {
            throw new IllegalStateException("PlayerPoints returned a null API instance.");
        }
        return new PlayerPointsBridge(api);
    }

    public int balance(UUID playerId) throws ReflectiveOperationException {
        Object value = api.getClass().getMethod("look", UUID.class).invoke(api, playerId);
        return ((Number) value).intValue();
    }

    public boolean give(UUID playerId, int amount) throws ReflectiveOperationException {
        Object result = api.getClass().getMethod("give", UUID.class, int.class).invoke(api, playerId, amount);
        return Boolean.TRUE.equals(result);
    }

    public boolean take(UUID playerId, int amount) throws ReflectiveOperationException {
        Object result = api.getClass().getMethod("take", UUID.class, int.class).invoke(api, playerId, amount);
        return Boolean.TRUE.equals(result);
    }
}

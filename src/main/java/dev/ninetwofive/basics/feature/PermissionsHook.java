package dev.ninetwofive.basics.feature;

import dev.ninetwofive.basics.BasicsPlugin;
import dev.ninetwofive.permissions.api.Permissions;
import dev.ninetwofive.permissions.api.PermissionsApi;
import dev.ninetwofive.permissions.api.PlayerData;
import dev.ninetwofive.permissions.api.event.PlayerDataRecalculateEvent;
import java.util.function.BiConsumer;
import java.util.function.IntSupplier;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Isolates the NineTwoFivePermissions API so the plugin loads without it. Every method checks that the plugin is
 * enabled before any API class is touched, and falls back to plain Bukkit permissions and config values when it is
 * not. The API's reads are in-memory lookups, safe on the async chat thread.
 */
final class PermissionsHook {

    private static final String PLUGIN = "NineTwoFivePermissions";

    private PermissionsHook() {
    }

    /** @return whether NineTwoFivePermissions is installed and enabled */
    static boolean enabled() {
        return Bukkit.getPluginManager().isPluginEnabled(PLUGIN);
    }

    /** @return the player's prefix and suffix, each {@code ""} when unset or without NineTwoFivePermissions */
    static @NotNull String[] prefixSuffix(@NotNull Player player) {
        PermissionsApi api = enabled() ? Permissions.apiOrNull() : null;
        if (api == null) {
            return new String[] {"", ""};
        }
        PlayerData data = api.data(player);
        return new String[] {orEmpty(data.prefix()), orEmpty(data.suffix())};
    }

    /**
     * The limit rule shared by homes and claim warps:
     * <ol>
     *     <li>unlimited ({@code -1}) if the player has {@code <key>.unlimited} by any means, including op defaults;</li>
     *     <li>with NineTwoFivePermissions, its {@code limit(player, key, fallback)}: meta {@code <key>}, then the
     *         highest granted {@code <key>.<n>};</li>
     *     <li>otherwise {@code fallback}, the limit from config.</li>
     * </ol>
     *
     * @return the limit, or {@code -1} for unlimited
     */
    static int limit(@NotNull Player player, @NotNull String key, @NotNull IntSupplier fallback) {
        if (player.hasPermission(key + ".unlimited")) {
            return -1;
        }
        int configured = fallback.getAsInt();
        PermissionsApi api = enabled() ? Permissions.apiOrNull() : null;
        if (api == null) {
            return configured;
        }
        int limit = api.limit(player, key, configured);
        return limit == PlayerData.UNLIMITED ? -1 : limit;
    }

    /**
     * Calls {@code onChange} with the player and their new prefix and suffix whenever NineTwoFivePermissions rebuilds
     * a player's data. Does nothing without NineTwoFivePermissions. May be called off the main thread.
     */
    static void onRecalculate(@NotNull BasicsPlugin plugin, @NotNull String module,
            @NotNull BiConsumer<Player, String[]> onChange) {
        if (enabled()) {
            plugin.listen(module, new RecalculateListener(onChange));
        }
    }

    private static String orEmpty(@Nullable String s) {
        return s == null ? "" : s;
    }

    /** Separate class so the event type is only loaded when NineTwoFivePermissions is present. */
    private static final class RecalculateListener implements Listener {

        private final BiConsumer<Player, String[]> onChange;

        RecalculateListener(BiConsumer<Player, String[]> onChange) {
            this.onChange = onChange;
        }

        @EventHandler(priority = EventPriority.MONITOR)
        public void onRecalculate(PlayerDataRecalculateEvent event) {
            PlayerData data = event.data();
            onChange.accept(event.getPlayer(), new String[] {orEmpty(data.prefix()), orEmpty(data.suffix())});
        }
    }
}

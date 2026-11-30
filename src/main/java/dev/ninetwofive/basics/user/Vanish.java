package dev.ninetwofive.basics.user;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/** Who is vanished. Core so /list, /msg and tab completion respect it even if moderation is off. */
public final class Vanish {

    public static final String SEE_PERMISSION = "basics.vanish.see";
    private final Set<UUID> vanished = ConcurrentHashMap.newKeySet();

    public boolean isVanished(@NotNull Player player) {
        return vanished.contains(player.getUniqueId());
    }

    public boolean canSee(@NotNull CommandSender viewer, @NotNull Player target) {
        return !vanished.contains(target.getUniqueId()) || viewer.hasPermission(SEE_PERMISSION)
                || viewer == target;
    }

    public boolean set(@NotNull UUID id, boolean value) {
        return value ? vanished.add(id) : vanished.remove(id);
    }

    public @NotNull Set<UUID> all() {
        return Set.copyOf(vanished);
    }
}

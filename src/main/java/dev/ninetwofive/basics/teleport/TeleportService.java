package dev.ninetwofive.basics.teleport;

import dev.ninetwofive.basics.Messages;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Teleports with an optional warmup. Pending warmups are checked by one task every few ticks that runs only
 * while at least one warmup is pending, instead of a PlayerMoveEvent listener that fires for every movement
 * packet. The teleport itself uses Paper's async chunk loading.
 */
public final class TeleportService implements Listener {

    public static final String BYPASS_PERMISSION = "basics.teleport.bypass-warmup";
    private static final long CHECK_PERIOD_TICKS = 5;

    private record Pending(Location destination, int blockX, int blockY, int blockZ, long dueAtTick,
                           @Nullable Runnable onArrive) {
    }

    private final Plugin plugin;
    private final Messages messages;
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();
    private int warmupSeconds;
    private boolean cancelOnMove;
    private boolean cancelOnDamage;
    private @Nullable BukkitTask task;
    private long tick;

    public TeleportService(@NotNull Plugin plugin, @NotNull Messages messages) {
        this.plugin = plugin;
        this.messages = messages;
        reload();
    }

    public void reload() {
        var c = plugin.getConfig();
        warmupSeconds = Math.max(0, c.getInt("teleport.warmup-seconds", 3));
        cancelOnMove = c.getBoolean("teleport.cancel-on-move", true);
        cancelOnDamage = c.getBoolean("teleport.cancel-on-damage", true);
    }

    /** Teleports after the configured warmup (skipped with the bypass permission). */
    public void teleport(@NotNull Player player, @NotNull Location destination, @Nullable Runnable onArrive) {
        if (warmupSeconds == 0 || player.hasPermission(BYPASS_PERMISSION)) {
            now(player, destination, onArrive);
            return;
        }
        Location at = player.getLocation();
        pending.put(player.getUniqueId(), new Pending(destination, at.getBlockX(), at.getBlockY(), at.getBlockZ(),
                tick + warmupSeconds * 20L, onArrive));
        messages.send(player, "teleport.warmup", Messages.p("seconds", warmupSeconds));
        ensureTask();
    }

    /** Teleports immediately, loading the destination chunk asynchronously. */
    public void now(@NotNull Player player, @NotNull Location destination, @Nullable Runnable onArrive) {
        pending.remove(player.getUniqueId());
        player.teleportAsync(destination, PlayerTeleportEvent.TeleportCause.COMMAND).thenAccept(ok -> {
            if (ok && onArrive != null) {
                onArrive.run();
            } else if (!ok) {
                messages.send(player, "teleport.failed");
            }
        });
    }

    public boolean cancel(@NotNull Player player) {
        return pending.remove(player.getUniqueId()) != null;
    }

    public boolean isPending(@NotNull Player player) {
        return pending.containsKey(player.getUniqueId());
    }

    private void ensureTask() {
        if (task == null) {
            Runnable check = plugin instanceof dev.ninetwofive.basics.BasicsPlugin b ? b.timed("teleport", this::check) : this::check;
            task = Bukkit.getScheduler().runTaskTimer(plugin, check, CHECK_PERIOD_TICKS, CHECK_PERIOD_TICKS);
        }
    }

    private void check() {
        tick += CHECK_PERIOD_TICKS;
        for (var entry : pending.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            Pending p = entry.getValue();
            if (player == null) {
                pending.remove(entry.getKey(), p);
                continue;
            }
            if (cancelOnMove) {
                Location at = player.getLocation();
                if (at.getBlockX() != p.blockX || at.getBlockY() != p.blockY || at.getBlockZ() != p.blockZ) {
                    pending.remove(entry.getKey(), p);
                    messages.send(player, "teleport.cancelled-move");
                    continue;
                }
            }
            if (tick >= p.dueAtTick && pending.remove(entry.getKey(), p)) {
                now(player, p.destination, p.onArrive);
            }
        }
        if (pending.isEmpty() && task != null) {
            task.cancel();
            task = null;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (cancelOnDamage && event.getEntity() instanceof Player player && pending.remove(player.getUniqueId()) != null) {
            messages.send(player, "teleport.cancelled-damage");
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        pending.remove(event.getPlayer().getUniqueId());
    }

    public void shutdown() {
        pending.clear();
        if (task != null) {
            task.cancel();
            task = null;
        }
    }
}

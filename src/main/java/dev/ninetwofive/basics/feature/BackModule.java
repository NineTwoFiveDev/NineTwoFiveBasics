package dev.ninetwofive.basics.feature;

import dev.ninetwofive.basics.BasicsPlugin;
import dev.ninetwofive.basics.command.Cmd;
import dev.ninetwofive.basics.module.Module;
import dev.ninetwofive.basics.util.Position;
import java.util.EnumSet;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.jetbrains.annotations.NotNull;

/** /back to the last teleport origin, or death point with basics.back.ondeath. Kept in memory only. */
public final class BackModule implements Module, Listener {

    private static final Set<TeleportCause> TRACKED = EnumSet.of(TeleportCause.COMMAND, TeleportCause.PLUGIN);
    private final BasicsPlugin plugin;

    public BackModule(@NotNull BasicsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String id() {
        return "back";
    }

    @Override
    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.commands().add(new BackCmd());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (TRACKED.contains(event.getCause()) && event.getPlayer().hasPermission("basics.back")) {
            plugin.users().get(event.getPlayer()).back(Position.of(event.getFrom()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getPlayer();
        if (player.hasPermission("basics.back.ondeath")) {
            plugin.users().get(player).back(Position.of(player.getLocation()));
        }
    }

    private final class BackCmd extends Cmd {
        BackCmd() {
            super(BackModule.this.plugin, "back", "basics.back", "Returns to your previous location.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player player = requirePlayer(sender);
            if (player == null) {
                return;
            }
            Position back = plugin.users().get(player).back();
            Location loc = back == null ? null : back.toLocation();
            if (loc == null) {
                msg.send(player, "back.none");
                return;
            }
            plugin.teleports().teleport(player, loc, () -> msg.send(player, "back.teleported"));
        }
    }
}

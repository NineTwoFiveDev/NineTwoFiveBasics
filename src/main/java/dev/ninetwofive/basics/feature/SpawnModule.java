package dev.ninetwofive.basics.feature;

import dev.ninetwofive.basics.BasicsPlugin;
import dev.ninetwofive.basics.command.Cmd;
import dev.ninetwofive.basics.module.Module;
import dev.ninetwofive.basics.util.Position;
import io.papermc.paper.event.player.AsyncPlayerSpawnLocationEvent;
import java.util.Collection;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** /spawn and /setspawn, plus optional spawn on first join, every join and respawn. */
public final class SpawnModule implements Module, Listener {

    private static final String KIND = "spawn";
    private static final String NAME = "default";
    private final BasicsPlugin plugin;

    public SpawnModule(@NotNull BasicsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String id() {
        return "spawn";
    }

    @Override
    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.commands().add(new SpawnCmd(), new SetSpawnCmd());
    }

    private @Nullable Location spawn() {
        Position pos = plugin.locations().get(KIND, NAME);
        return pos == null ? null : pos.toLocation();
    }

    // Runs off the main thread; reads only the in-memory location store.
    @EventHandler(priority = EventPriority.HIGH)
    public void onSpawnLocation(AsyncPlayerSpawnLocationEvent event) {
        var c = plugin.getConfig();
        if (c.getBoolean("spawn.on-join", false) || (event.isNewPlayer() && c.getBoolean("spawn.on-first-join", true))) {
            Location spawn = spawn();
            if (spawn != null) {
                event.setSpawnLocation(spawn);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent event) {
        if (!plugin.getConfig().getBoolean("spawn.on-respawn", true)) {
            return;
        }
        boolean bed = event.isBedSpawn() || event.isAnchorSpawn();
        if (bed && !plugin.getConfig().getBoolean("spawn.override-beds", false)) {
            return;
        }
        Location spawn = spawn();
        if (spawn != null) {
            event.setRespawnLocation(spawn);
        }
    }

    private final class SpawnCmd extends Cmd {
        SpawnCmd() {
            super(SpawnModule.this.plugin, "spawn", "basics.spawn", "Teleports to the server spawn.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player target = selfOrOther(sender, args, 0, "basics.spawn.others");
            if (target == null) {
                return;
            }
            Location spawn = spawn();
            if (spawn == null) {
                msg.send(sender, "spawn.not-set");
                return;
            }
            if (target == sender) {
                plugin.teleports().teleport(target, spawn, () -> msg.send(target, "spawn.teleported"));
            } else {
                plugin.teleports().now(target, spawn, () -> msg.send(target, "spawn.teleported"));
                msg.send(sender, "spawn.teleported-other", dev.ninetwofive.basics.Messages.p("name", target.getName()));
            }
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            return args.length == 1 && sender.hasPermission("basics.spawn.others") ? onlineNames(sender, args[0]) : List.of();
        }
    }

    private final class SetSpawnCmd extends Cmd {
        SetSpawnCmd() {
            super(SpawnModule.this.plugin, "setspawn", "basics.setspawn", "Sets the server spawn to where you stand.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player player = requirePlayer(sender);
            if (player == null) {
                return;
            }
            plugin.locations().set(KIND, NAME, Position.of(player.getLocation()));
            msg.send(player, "spawn.set");
        }
    }
}

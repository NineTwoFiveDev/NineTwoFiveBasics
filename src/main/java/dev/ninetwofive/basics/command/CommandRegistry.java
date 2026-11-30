package dev.ninetwofive.basics.command;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

/** Collects commands from enabled modules and registers them in one Brigadier lifecycle pass. */
public final class CommandRegistry {

    private final List<Cmd> commands = new ArrayList<>();

    public void add(@NotNull Cmd... cmds) {
        commands.addAll(List.of(cmds));
    }

    public void install(@NotNull JavaPlugin plugin) {
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            for (Cmd cmd : commands) {
                event.registrar().register(cmd.name(), cmd.description(), cmd.aliases(), cmd);
            }
        });
    }

    public int size() {
        return commands.size();
    }
}

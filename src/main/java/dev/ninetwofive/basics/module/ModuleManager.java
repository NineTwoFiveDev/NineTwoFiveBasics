package dev.ninetwofive.basics.module;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.logging.Level;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.bukkit.plugin.Plugin;

/** Enables only the modules switched on in config.yml, in registration order, and disables them in reverse. */
public final class ModuleManager {

    private final Plugin plugin;
    private final List<Module> enabled = new ArrayList<>();

    public ModuleManager(@NotNull Plugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Builds and enables a module only when {@code modules.<id>} is true. The factory is not called otherwise,
     * so a disabled module allocates nothing.
     */
    public void register(@NotNull String id, @NotNull Supplier<? extends Module> factory) {
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("modules");
        if (!isEnabled(section, id)) {
            return;
        }
        Module module = factory.get();
        if (plugin instanceof dev.ninetwofive.basics.BasicsPlugin basics) {
            basics.commands().owner(id);
        }
        try {
            module.enable();
            enabled.add(module);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Module '" + id + "' failed to enable", e);
        }
    }

    static boolean isEnabled(@Nullable ConfigurationSection modules, @NotNull String id) {
        return modules == null || modules.getBoolean(id, true);
    }

    public void disableAll() {
        for (int i = enabled.size() - 1; i >= 0; i--) {
            Module module = enabled.get(i);
            try {
                module.disable();
            } catch (RuntimeException e) {
                plugin.getLogger().log(Level.WARNING, "Module '" + module.id() + "' failed to disable", e);
            }
        }
        enabled.clear();
    }

    public void reloadAll() {
        for (Module module : enabled) {
            try {
                module.reload();
            } catch (RuntimeException e) {
                plugin.getLogger().log(Level.WARNING, "Module '" + module.id() + "' failed to reload", e);
            }
        }
    }

    public @NotNull List<Module> enabled() {
        return List.copyOf(enabled);
    }
}

package dev.ninetwofive.basics;

import dev.ninetwofive.basics.module.ModuleManager;
import dev.ninetwofive.basics.storage.Database;
import java.util.Objects;
import org.bukkit.plugin.java.JavaPlugin;

public final class BasicsPlugin extends JavaPlugin {

    private Database database;
    private ModuleManager modules;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        database = Database.open(Objects.requireNonNull(getConfig().getConfigurationSection("storage"),
                "config.yml is missing the storage section"), getDataFolder());
        modules = new ModuleManager(this);
        // Feature modules register here once the v1 scope is confirmed, e.g.
        // modules.register("homes", () -> new HomesModule(this, database));
        getLogger().info("Enabled " + modules.enabled().size() + " module(s), storage: "
                + (database.isSqlite() ? "SQLite" : "MySQL"));
    }

    @Override
    public void onDisable() {
        if (modules != null) {
            modules.disableAll();
        }
        if (database != null) {
            database.close();
        }
    }

    public Database database() {
        return database;
    }
}

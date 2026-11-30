package dev.ninetwofive.basics;

import static dev.ninetwofive.basics.Messages.p;

import dev.ninetwofive.basics.command.Cmd;
import dev.ninetwofive.basics.command.CommandRegistry;
import dev.ninetwofive.basics.feature.AdminModule;
import dev.ninetwofive.basics.feature.BackModule;
import dev.ninetwofive.basics.feature.ChatModule;
import dev.ninetwofive.basics.feature.HomesModule;
import dev.ninetwofive.basics.feature.KitsModule;
import dev.ninetwofive.basics.feature.MessagingModule;
import dev.ninetwofive.basics.feature.ModerationModule;
import dev.ninetwofive.basics.feature.SpawnModule;
import dev.ninetwofive.basics.feature.TpaModule;
import dev.ninetwofive.basics.feature.WarpsModule;
import dev.ninetwofive.basics.module.ModuleManager;
import dev.ninetwofive.basics.storage.Database;
import dev.ninetwofive.basics.storage.LocationStore;
import dev.ninetwofive.basics.storage.Schema;
import dev.ninetwofive.basics.teleport.TeleportService;
import dev.ninetwofive.basics.user.UserService;
import dev.ninetwofive.basics.user.Vanish;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

public final class BasicsPlugin extends JavaPlugin {

    private final Messages messages = new Messages();
    private final Vanish vanish = new Vanish();
    private final dev.ninetwofive.basics.perf.Timings timings = new dev.ninetwofive.basics.perf.Timings();
    private final CommandRegistry commands = new CommandRegistry(timings);
    private Database database;
    private LocationStore locations;
    private UserService users;
    private dev.ninetwofive.basics.storage.History history;
    private TeleportService teleports;
    private ModuleManager modules;
    private volatile java.util.function.Predicate<java.util.UUID> afkCheck = id -> false;
    private volatile java.util.function.BiPredicate<org.bukkit.entity.Player, org.bukkit.Location> claimGuard = (p, l) -> true;
    private volatile java.util.function.ToLongFunction<java.util.UUID> playtimeLookup = id -> -1;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        messages.load(this);
        try {
            database = Database.open(Objects.requireNonNull(getConfig().getConfigurationSection("storage"),
                    "config.yml is missing the storage section"), getDataFolder());
            database.run(c -> {
                Schema.create(c, database.isSqlite());
                return null;
            }).join();
            locations = new LocationStore(database);
            locations.load();
        } catch (RuntimeException e) {
            getLogger().log(Level.SEVERE, "Could not open storage; disabling NineTwoFiveBasics", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        users = new UserService(this, database, messages);
        history = new dev.ninetwofive.basics.storage.History(database);
        teleports = new TeleportService(this, messages);
        database.timeWith(timings.bucket("storage (off-thread)"));
        listen("core", users);
        listen("teleport", teleports);
        listen("gui", new dev.ninetwofive.basics.gui.MenuListener());

        modules = new ModuleManager(this);
        modules.register("spawn", () -> new SpawnModule(this));
        modules.register("homes", () -> new HomesModule(this));
        modules.register("warps", () -> new WarpsModule(this));
        modules.register("tpa", () -> new TpaModule(this));
        modules.register("back", () -> new BackModule(this));
        modules.register("messaging", () -> new MessagingModule(this));
        modules.register("chat", () -> new ChatModule(this));
        modules.register("admin", () -> new AdminModule(this));
        modules.register("moderation", () -> new ModerationModule(this));
        modules.register("kits", () -> new KitsModule(this));
        modules.register("afk", () -> new dev.ninetwofive.basics.feature.AfkModule(this));
        modules.register("playtime", () -> new dev.ninetwofive.basics.feature.PlaytimeModule(this));
        modules.register("staff", () -> new dev.ninetwofive.basics.feature.StaffModule(this));
        modules.register("discord", () -> new dev.ninetwofive.basics.feature.DiscordModule(this));
        if (getServer().getPluginManager().isPluginEnabled("ClaimMe")) {
            modules.register("claims", () -> new dev.ninetwofive.basics.feature.ClaimsModule(this));
        }
        commands.add(new BasicsCmd());
        commands.install(this);

        getLogger().info("Enabled " + modules.enabled().size() + " modules and " + commands.size() + " commands ("
                + (database.isSqlite() ? "SQLite" : "MySQL") + ")");
    }

    @Override
    public void onDisable() {
        if (teleports != null) {
            teleports.shutdown();
        }
        if (modules != null) {
            modules.disableAll();
        }
        if (database != null) {
            database.close(); // waits for queued writes
        }
    }

    public @NotNull Messages messages() { return messages; }
    public @NotNull Vanish vanish() { return vanish; }
    public @NotNull CommandRegistry commands() { return commands; }
    public @NotNull dev.ninetwofive.basics.perf.Timings timings() { return timings; }
    public @NotNull ModuleManager modules() { return modules; }

    /** Registers a listener whose handlers are timed under {@code module} in /basics perf. */
    public void listen(@NotNull String module, @NotNull org.bukkit.event.Listener listener) {
        timings.register(this, module, listener);
    }

    /** Wraps a repeating task so it is timed under {@code module} in /basics perf. */
    public @NotNull Runnable timed(@NotNull String module, @NotNull Runnable task) {
        return timings.timed(module, task);
    }
    public @NotNull Database database() { return database; }
    public @NotNull LocationStore locations() { return locations; }
    public @NotNull UserService users() { return users; }
    public @NotNull dev.ninetwofive.basics.storage.History history() { return history; }
    public @NotNull TeleportService teleports() { return teleports; }

    /** Whether list commands (/homes, /warps, /kit, /tparequests) open a menu for players. */
    public boolean guiEnabled() { return getConfig().getBoolean("gui.enabled", true); }

    /** True if the AFK module is on and the player is AFK. */
    public boolean isAfk(@NotNull java.util.UUID id) { return afkCheck.test(id); }

    /** Active playtime in seconds for an online player, or -1 if the playtime module is off or still loading. */
    public long activePlaytime(@NotNull java.util.UUID id) { return playtimeLookup.applyAsLong(id); }

    public void setPlaytimeLookup(@NotNull java.util.function.ToLongFunction<java.util.UUID> lookup) { this.playtimeLookup = lookup; }

    /**
     * Whether a player may teleport to (or set a home at) a location under claim rules. Always true unless the
     * claims module is on; it sends its own denial message when it returns false.
     */
    public boolean claimAllows(@NotNull org.bukkit.entity.Player player, @NotNull org.bukkit.Location location) {
        return claimGuard.test(player, location);
    }

    public void setClaimGuard(@NotNull java.util.function.BiPredicate<org.bukkit.entity.Player, org.bukkit.Location> guard) {
        this.claimGuard = guard;
    }

    public void setAfkCheck(@NotNull java.util.function.Predicate<java.util.UUID> check) { this.afkCheck = check; }

    private final class BasicsCmd extends Cmd {
        BasicsCmd() {
            super(BasicsPlugin.this, "basics", "basics.admin", "NineTwoFiveBasics admin commands.", "ntfb");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length >= 1 && args[0].equalsIgnoreCase("perf")) {
                if (args.length == 2 && args[1].equalsIgnoreCase("reset")) {
                    timings.reset();
                    msg.send(sender, "perf.reset");
                } else {
                    dev.ninetwofive.basics.perf.PerfPanel.show(BasicsPlugin.this, sender);
                }
                return;
            }
            if (args.length >= 1 && args[0].equalsIgnoreCase("import")) {
                if (args.length != 2 || !args[1].equalsIgnoreCase("essentials")) {
                    usage(sender, "import essentials");
                    return;
                }
                new dev.ninetwofive.basics.migrate.EssentialsImporter(BasicsPlugin.this).run(sender);
                return;
            }
            if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
                reloadConfig();
                messages.load(BasicsPlugin.this);
                teleports.reload();
                locations.load();
                modules.reloadAll();
                msg.send(sender, "admin.reloaded");
                return;
            }
            msg.send(sender, "admin.version", p("version", getPluginMeta().getVersion()),
                    p("modules", String.join(", ", modules.enabled().stream().map(m -> m.id()).toList())));
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length == 2) {
                return args[0].equalsIgnoreCase("perf") ? filter(List.of("reset"), args[1])
                        : args[0].equalsIgnoreCase("import") ? filter(List.of("essentials"), args[1]) : List.of();
            }
            return args.length == 1 ? filter(List.of("reload", "version", "perf", "import"), args[0]) : List.of();
        }
    }
}

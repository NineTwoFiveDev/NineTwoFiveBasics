package dev.ninetwofive.basics.feature;

import static dev.ninetwofive.basics.Messages.p;

import dev.ninetwofive.basics.BasicsPlugin;
import dev.ninetwofive.basics.Messages;
import dev.ninetwofive.basics.command.Cmd;
import dev.ninetwofive.basics.module.Module;
import io.papermc.paper.event.player.AsyncChatEvent;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

/**
 * AFK detection that AFK pools and water streams can't fool. Only things a person has to do count as activity:
 * pressing movement keys (Paper's PlayerInputEvent, which fires on key changes, not every tick), turning the
 * camera, chatting, running commands and interacting. Being pushed by water, pistons or minecarts changes the
 * position but none of these, so the player still goes AFK. One task every 2 seconds samples the camera.
 */
public final class AfkModule implements Module, Listener {

    private static final long CHECK_TICKS = 40;
    /** Camera movement smaller than this (degrees) is treated as noise. */
    private static final float ROTATION_THRESHOLD = 1.5f;

    private static final class State {
        volatile long lastActive = System.currentTimeMillis();
        volatile boolean afk;
        volatile boolean manual;
        float yaw;
        float pitch;
    }

    private final BasicsPlugin plugin;
    private final Map<UUID, State> states = new ConcurrentHashMap<>();
    private long idleMillis;
    private long kickMillis;
    private boolean broadcast;
    private String tabFormat;
    private BukkitTask task;

    public AfkModule(@NotNull BasicsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String id() {
        return "afk";
    }

    @Override
    public void enable() {
        var c = plugin.getConfig();
        idleMillis = Math.max(30, c.getLong("afk.idle-seconds", 300)) * 1000L;
        kickMillis = Math.max(0, c.getLong("afk.kick-after-seconds", 0)) * 1000L;
        broadcast = c.getBoolean("afk.broadcast", true);
        tabFormat = c.getString("afk.tab-format", "<gray>[AFK] <name>");
        for (Player p : Bukkit.getOnlinePlayers()) {
            track(p);
        }
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.setAfkCheck(this::isAfk);
        plugin.commands().add(new AfkCmd());
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::check, CHECK_TICKS, CHECK_TICKS);
    }

    @Override
    public void disable() {
        if (task != null) {
            task.cancel();
        }
        plugin.setAfkCheck(id -> false);
    }

    public boolean isAfk(@NotNull UUID id) {
        State s = states.get(id);
        return s != null && s.afk;
    }

    private void track(Player player) {
        State s = new State();
        Location l = player.getLocation();
        s.yaw = l.getYaw();
        s.pitch = l.getPitch();
        states.put(player.getUniqueId(), s);
    }

    /** Records activity; brings the player back if they were AFK. Safe from any thread. */
    private void active(Player player) {
        State s = states.get(player.getUniqueId());
        if (s == null) {
            return;
        }
        s.lastActive = System.currentTimeMillis();
        if (s.afk) {
            if (Bukkit.isPrimaryThread()) {
                setAfk(player, s, false, false);
            } else {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (s.afk) {
                        setAfk(player, s, false, false);
                    }
                });
            }
        }
    }

    private void setAfk(Player player, State s, boolean afk, boolean manual) {
        s.afk = afk;
        s.manual = afk && manual;
        if (afk) {
            player.playerListName(Messages.parse(tabFormat, Messages.c("name", player.name())));
        } else {
            s.lastActive = System.currentTimeMillis();
            player.playerListName(null);
        }
        if (broadcast && !plugin.vanish().isVanished(player)) {
            Bukkit.getServer().sendMessage(plugin.messages().get(afk ? "afk.now-afk" : "afk.back", p("name", player.getName())));
        } else {
            plugin.messages().send(player, afk ? "afk.now-afk" : "afk.back", p("name", player.getName()));
        }
    }

    private void check() {
        long now = System.currentTimeMillis();
        for (Player player : Bukkit.getOnlinePlayers()) {
            State s = states.get(player.getUniqueId());
            if (s == null) {
                continue;
            }
            Location l = player.getLocation();
            if (Math.abs(l.getYaw() - s.yaw) > ROTATION_THRESHOLD || Math.abs(l.getPitch() - s.pitch) > ROTATION_THRESHOLD) {
                s.yaw = l.getYaw();
                s.pitch = l.getPitch();
                if (!s.manual) {
                    active(player);
                }
            }
            long idle = now - s.lastActive;
            if (!s.afk && idle >= idleMillis && !player.hasPermission("basics.afk.exempt")) {
                setAfk(player, s, true, false);
            }
            if (s.afk && kickMillis > 0 && idle >= idleMillis + kickMillis && !player.hasPermission("basics.afk.kick-exempt")) {
                player.kick(plugin.messages().get("afk.kicked"));
            }
        }
    }

    // ---- activity sources ---------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInput(PlayerInputEvent event) {
        Input in = event.getInput();
        if (in.isForward() || in.isBackward() || in.isLeft() || in.isRight() || in.isJump() || in.isSneak()) {
            active(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        active(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        String cmd = event.getMessage().toLowerCase(java.util.Locale.ROOT);
        if (!cmd.equals("/afk") && !cmd.startsWith("/afk ")) {
            active(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent event) {
        active(event.getPlayer());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        track(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        states.remove(event.getPlayer().getUniqueId());
    }

    private final class AfkCmd extends Cmd {
        AfkCmd() {
            super(AfkModule.this.plugin, "afk", "basics.afk", "Marks you as away.", "away");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player player = requirePlayer(sender);
            if (player == null) {
                return;
            }
            State s = states.get(player.getUniqueId());
            if (s != null) {
                setAfk(player, s, !s.afk, true);
            }
        }
    }
}

package dev.ninetwofive.basics.feature;

import static dev.ninetwofive.basics.Messages.p;

import dev.ninetwofive.basics.BasicsPlugin;
import dev.ninetwofive.basics.command.Cmd;
import dev.ninetwofive.basics.module.Module;
import dev.ninetwofive.basics.storage.Database;
import dev.ninetwofive.basics.util.Durations;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

/**
 * Tracks total and active (not AFK) playtime and hands out rewards. Time is accounted once a minute in memory and
 * saved as additive updates every few minutes, so a slow load or an overlapping save can never lose time.
 * Money rewards are paid through NineTwoFiveBanking when it is installed.
 */
public final class PlaytimeModule implements Module, Listener {

    /** A reward: once at {@code afterSeconds} of active time, or every {@code everySeconds}. */
    record Reward(String id, long afterSeconds, long everySeconds, BigDecimal money, List<String> commands, String message) {

        /** How many times a player with this much active time has earned it. */
        long earned(long activeSeconds) {
            if (everySeconds > 0) {
                return activeSeconds / everySeconds;
            }
            return activeSeconds >= afterSeconds ? 1 : 0;
        }
    }

    private static final class Session {
        volatile long baseTotal = -1; // -1 until loaded
        volatile long baseActive;
        long unsavedTotalMs;
        long unsavedActiveMs;
        long lastAccount = System.currentTimeMillis();
        final Map<String, Long> claimed = new HashMap<>();
    }

    private final BasicsPlugin plugin;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final List<Reward> rewards = new ArrayList<>();
    private Database db;
    private BukkitTask accountTask;
    private BukkitTask saveTask;
    private boolean banking;

    public PlaytimeModule(@NotNull BasicsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String id() {
        return "playtime";
    }

    @Override
    public void enable() {
        db = plugin.database();
        banking = Bukkit.getPluginManager().isPluginEnabled("NineTwoFiveBanking");
        loadRewards(plugin.getConfig().getConfigurationSection("playtime.rewards"));
        for (Player p : Bukkit.getOnlinePlayers()) {
            begin(p.getUniqueId());
        }
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.setPlaytimeLookup(this::activeSeconds);
        plugin.commands().add(new PlaytimeCmd(), new PlaytimeTopCmd());
        accountTask = Bukkit.getScheduler().runTaskTimer(plugin, this::accountAll, 1200, 1200);
        long saveTicks = Math.max(1, plugin.getConfig().getLong("playtime.save-minutes", 5)) * 1200L;
        saveTask = Bukkit.getScheduler().runTaskTimer(plugin, this::saveAll, saveTicks, saveTicks);
    }

    @Override
    public void disable() {
        accountTask.cancel();
        saveTask.cancel();
        accountAll();
        saveAll();
        plugin.setPlaytimeLookup(id -> -1);
    }

    void loadRewards(ConfigurationSection section) {
        rewards.clear();
        if (section == null) {
            return;
        }
        for (String id : section.getKeys(false)) {
            ConfigurationSection r = section.getConfigurationSection(id);
            if (r == null) {
                continue;
            }
            Duration after = r.isString("after") ? Durations.parse(r.getString("after", "")) : null;
            Duration every = r.isString("every") ? Durations.parse(r.getString("every", "")) : null;
            if (after == null && every == null) {
                plugin.getLogger().warning("Playtime reward '" + id + "' needs 'after' or 'every' (e.g. 1h)");
                continue;
            }
            BigDecimal money;
            try {
                money = new BigDecimal(r.getString("money", "0"));
            } catch (NumberFormatException e) {
                plugin.getLogger().warning("Playtime reward '" + id + "' has an invalid money amount");
                continue;
            }
            rewards.add(new Reward(id, after == null ? 0 : after.toSeconds(), every == null ? 0 : every.toSeconds(),
                    money, r.getStringList("commands"), r.getString("message", "")));
        }
    }

    private long activeSeconds(UUID id) {
        Session s = sessions.get(id);
        if (s == null || s.baseTotal < 0) {
            return -1;
        }
        synchronized (s) {
            return s.baseActive + s.unsavedActiveMs / 1000;
        }
    }

    private long totalSeconds(Session s) {
        synchronized (s) {
            return Math.max(0, s.baseTotal) + s.unsavedTotalMs / 1000;
        }
    }

    // ---- lifecycle ----------------------------------------------------------------------------------------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        begin(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        Session s = sessions.get(id);
        if (s != null) {
            account(id, s, System.currentTimeMillis());
            save(id, s);
            sessions.remove(id, s);
        }
    }

    private void begin(UUID id) {
        Session s = new Session();
        sessions.put(id, s);
        db.supply(c -> {
            long[] times = {0, 0};
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT total_seconds, active_seconds FROM basics_playtime WHERE uuid = ?")) {
                ps.setString(1, id.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        times[0] = rs.getLong(1);
                        times[1] = rs.getLong(2);
                    }
                }
            }
            Map<String, Long> claimed = new HashMap<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT reward, times FROM basics_playtime_rewards WHERE uuid = ?")) {
                ps.setString(1, id.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        claimed.put(rs.getString(1), rs.getLong(2));
                    }
                }
            }
            return Map.entry(times, claimed);
        }).thenAccept(result -> Bukkit.getScheduler().runTask(plugin, () -> {
            synchronized (s) {
                s.baseActive = result.getKey()[1];
                s.claimed.putAll(result.getValue());
                s.baseTotal = result.getKey()[0];
            }
        })).exceptionally(e -> {
            plugin.getLogger().log(Level.WARNING, "Could not load playtime for " + id, e);
            return null;
        });
    }

    private void account(UUID id, Session s, long now) {
        synchronized (s) {
            long delta = Math.max(0, now - s.lastAccount);
            s.lastAccount = now;
            s.unsavedTotalMs += delta;
            if (!plugin.isAfk(id)) {
                s.unsavedActiveMs += delta;
            }
        }
    }

    private void accountAll() {
        long now = System.currentTimeMillis();
        for (Player player : Bukkit.getOnlinePlayers()) {
            Session s = sessions.get(player.getUniqueId());
            if (s != null) {
                account(player.getUniqueId(), s, now);
                if (s.baseTotal >= 0) {
                    checkRewards(player, s);
                }
            }
        }
    }

    private void saveAll() {
        sessions.forEach(this::save);
    }

    /** Moves whole unsaved seconds into an additive database update. */
    private void save(UUID id, Session s) {
        long addTotal;
        long addActive;
        synchronized (s) {
            if (s.baseTotal < 0) {
                return; // not loaded yet; keep the time in memory so the load and this save can't overlap
            }
            addTotal = s.unsavedTotalMs / 1000;
            addActive = s.unsavedActiveMs / 1000;
            if (addTotal == 0 && addActive == 0) {
                return;
            }
            s.unsavedTotalMs -= addTotal * 1000;
            s.unsavedActiveMs -= addActive * 1000;
            s.baseTotal += addTotal;
            s.baseActive += addActive;
        }
        db.run(c -> addPlaytime(c, id, addTotal, addActive));
    }

    static int addPlaytime(Connection c, UUID id, long addTotal, long addActive) throws SQLException {
        try (PreparedStatement up = c.prepareStatement(
                "UPDATE basics_playtime SET total_seconds = total_seconds + ?, active_seconds = active_seconds + ? WHERE uuid = ?")) {
            up.setLong(1, addTotal);
            up.setLong(2, addActive);
            up.setString(3, id.toString());
            if (up.executeUpdate() > 0) {
                return 1;
            }
        }
        try (PreparedStatement in = c.prepareStatement(
                "INSERT INTO basics_playtime (uuid, total_seconds, active_seconds) VALUES (?, ?, ?)")) {
            in.setString(1, id.toString());
            in.setLong(2, addTotal);
            in.setLong(3, addActive);
            return in.executeUpdate();
        }
    }

    // ---- rewards ------------------------------------------------------------------------------------------

    private void checkRewards(Player player, Session s) {
        long active = activeSeconds(player.getUniqueId());
        for (Reward reward : rewards) {
            long earned = reward.earned(active);
            long claimed = s.claimed.getOrDefault(reward.id(), 0L);
            if (earned <= claimed) {
                continue;
            }
            if (reward.everySeconds() > 0 && claimed == 0 && earned > 1) {
                // First time this repeating reward is seen for an existing player: start counting from now,
                // instead of paying out their whole history at once.
                claimed = earned - 1;
            }
            s.claimed.put(reward.id(), earned);
            long times = earned;
            db.run(c -> {
                try (PreparedStatement ps = c.prepareStatement(
                        "REPLACE INTO basics_playtime_rewards (uuid, reward, times) VALUES (?, ?, ?)")) {
                    ps.setString(1, player.getUniqueId().toString());
                    ps.setString(2, reward.id());
                    ps.setLong(3, times);
                    return ps.executeUpdate();
                }
            });
            for (long i = claimed; i < earned; i++) {
                give(player, reward);
            }
        }
    }

    private void give(Player player, Reward reward) {
        String paid = "";
        if (reward.money().signum() > 0) {
            if (banking) {
                String formatted = BankingHook.deposit(player.getUniqueId(), reward.money());
                paid = formatted == null ? "" : formatted;
                if (formatted == null) {
                    plugin.getLogger().warning("NineTwoFiveBanking refused playtime reward '" + reward.id() + "' for " + player.getName());
                }
            } else {
                plugin.getLogger().warning("Playtime reward '" + reward.id() + "' has money but NineTwoFiveBanking isn't installed");
            }
        }
        for (String command : reward.commands()) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                    command.replace("<name>", player.getName()).replace("<uuid>", player.getUniqueId().toString()));
        }
        if (!reward.message().isEmpty()) {
            player.sendMessage(dev.ninetwofive.basics.Messages.parse(reward.message(), p("money", paid), p("name", player.getName())));
        }
    }

    // ---- commands -----------------------------------------------------------------------------------------

    private final class PlaytimeCmd extends Cmd {
        PlaytimeCmd() {
            super(PlaytimeModule.this.plugin, "playtime", "basics.playtime", "Shows playtime.", "pt");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length == 0) {
                Player player = requirePlayer(sender);
                if (player == null) {
                    return;
                }
                Session s = sessions.get(player.getUniqueId());
                if (s == null || s.baseTotal < 0) {
                    msg.send(sender, "playtime.loading");
                    return;
                }
                show(sender, player.getName(), totalSeconds(s), activeSeconds(player.getUniqueId()));
                return;
            }
            if (!sender.hasPermission("basics.playtime.others")) {
                msg.send(sender, "error.no-permission");
                return;
            }
            plugin.users().findProfile(args[0]).thenCompose(profile -> {
                if (profile.isEmpty()) {
                    msg.send(sender, "error.player-not-found", p("name", args[0]));
                    return java.util.concurrent.CompletableFuture.completedFuture(null);
                }
                UUID id = profile.get().id();
                Session s = sessions.get(id);
                if (s != null && s.baseTotal >= 0) {
                    show(sender, profile.get().name(), totalSeconds(s), activeSeconds(id));
                    return java.util.concurrent.CompletableFuture.completedFuture(null);
                }
                return db.supply(c -> {
                    try (PreparedStatement ps = c.prepareStatement(
                            "SELECT total_seconds, active_seconds FROM basics_playtime WHERE uuid = ?")) {
                        ps.setString(1, id.toString());
                        try (ResultSet rs = ps.executeQuery()) {
                            long t = rs.next() ? rs.getLong(1) : 0;
                            long a = t == 0 ? 0 : rs.getLong(2);
                            show(sender, profile.get().name(), t, a);
                            return null;
                        }
                    }
                });
            });
        }

        private void show(CommandSender to, String name, long total, long active) {
            msg.send(to, "playtime.show", p("name", name), p("total", Durations.format(Duration.ofSeconds(total))),
                    p("active", Durations.format(Duration.ofSeconds(active))));
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            return args.length == 1 && sender.hasPermission("basics.playtime.others") ? onlineNames(sender, args[0]) : List.of();
        }
    }

    private final class PlaytimeTopCmd extends Cmd {
        PlaytimeTopCmd() {
            super(PlaytimeModule.this.plugin, "playtimetop", "basics.playtime.top", "Shows the most active players.", "pttop");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            saveAll(); // so the online players' latest minutes are included; queued before the read below
            db.supply(c -> {
                List<String[]> rows = new ArrayList<>();
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT p.name, t.active_seconds FROM basics_playtime t JOIN basics_players p ON p.uuid = t.uuid "
                                + "ORDER BY t.active_seconds DESC LIMIT 10");
                     ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        rows.add(new String[] {rs.getString(1), Durations.format(Duration.ofSeconds(rs.getLong(2)))});
                    }
                }
                return rows;
            }).thenAccept(rows -> {
                msg.send(sender, "playtime.top-header");
                for (int i = 0; i < rows.size(); i++) {
                    msg.send(sender, "playtime.top-line", p("rank", i + 1), p("name", rows.get(i)[0]), p("time", rows.get(i)[1]));
                }
            });
        }
    }
}

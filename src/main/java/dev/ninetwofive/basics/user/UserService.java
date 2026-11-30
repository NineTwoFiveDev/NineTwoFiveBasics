package dev.ninetwofive.basics.user;

import dev.ninetwofive.basics.Messages;
import dev.ninetwofive.basics.storage.Database;
import dev.ninetwofive.basics.util.Position;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Loads a player's data on the async pre-login thread, keeps it in memory while they are online, and writes
 * every change through to the database on the storage thread. Nothing here blocks the main thread.
 */
public final class UserService implements Listener {

    /** A player known to the server, online or not. */
    public record Profile(@NotNull UUID id, @NotNull String name, long lastSeen) {
    }

    private final Plugin plugin;
    private final Database db;
    private final Messages messages;
    private final Map<UUID, User> online = new ConcurrentHashMap<>();
    private final Map<UUID, User> pending = new ConcurrentHashMap<>();

    public UserService(@NotNull Plugin plugin, @NotNull Database db, @NotNull Messages messages) {
        this.plugin = plugin;
        this.db = db;
        this.messages = messages;
    }

    /** Data for an online player. Always non-null between join and quit. */
    public @NotNull User get(@NotNull Player player) {
        User user = online.get(player.getUniqueId());
        if (user == null) {
            // Only possible if another plugin let the player in without pre-login; load in the background.
            user = new User(player.getUniqueId(), player.getName(), System.currentTimeMillis());
            online.put(player.getUniqueId(), user);
            load(player.getUniqueId(), player.getName()).thenAccept(loaded -> online.replace(player.getUniqueId(), loaded));
        }
        return user;
    }

    public @Nullable User getIfOnline(@NotNull UUID id) {
        return online.get(id);
    }

    // ---- lifecycle ----------------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        try {
            pending.put(event.getUniqueId(), load(event.getUniqueId(), event.getName()).get(10, TimeUnit.SECONDS));
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Could not load data for " + event.getName(), e);
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, messages.get("error.data-load-failed"));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        User user = pending.remove(player.getUniqueId());
        if (user != null) {
            online.put(player.getUniqueId(), user);
        } else {
            get(player);
        }
        touch(player.getUniqueId(), player.getName());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        online.remove(id);
        pending.remove(id);
        touch(id, event.getPlayer().getName());
    }

    private CompletableFuture<User> load(UUID id, String name) {
        return db.supply(c -> {
            String key = id.toString();
            User user;
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT first_join, social_spy, mute_until, mute_reason FROM basics_players WHERE uuid = ?")) {
                ps.setString(1, key);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        user = new User(id, name, rs.getLong(1));
                        user.socialSpy = rs.getBoolean(2);
                        user.muteUntil = rs.getLong(3);
                        user.muteReason = rs.getString(4);
                    } else {
                        user = new User(id, name, System.currentTimeMillis());
                    }
                }
            }
            user.homes.putAll(readHomes(c, id));
            try (PreparedStatement ps = c.prepareStatement("SELECT ignored FROM basics_ignores WHERE uuid = ?")) {
                ps.setString(1, key);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        user.ignored.add(UUID.fromString(rs.getString(1)));
                    }
                }
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT kit, used_at FROM basics_kit_usage WHERE uuid = ?")) {
                ps.setString(1, key);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        user.kitUsage.put(rs.getString(1), rs.getLong(2));
                    }
                }
            }
            return user;
        });
    }

    /** Inserts or refreshes the player's row (name, last seen) without touching their settings. */
    private void touch(UUID id, String name) {
        long now = System.currentTimeMillis();
        db.run(c -> {
            try (PreparedStatement up = c.prepareStatement(
                    "UPDATE basics_players SET name = ?, name_lower = ?, last_seen = ? WHERE uuid = ?")) {
                up.setString(1, name);
                up.setString(2, name.toLowerCase(Locale.ROOT));
                up.setLong(3, now);
                up.setString(4, id.toString());
                if (up.executeUpdate() > 0) {
                    return null;
                }
            }
            try (PreparedStatement in = c.prepareStatement(
                    "INSERT INTO basics_players (uuid, name, name_lower, first_join, last_seen) VALUES (?, ?, ?, ?, ?)")) {
                in.setString(1, id.toString());
                in.setString(2, name);
                in.setString(3, name.toLowerCase(Locale.ROOT));
                in.setLong(4, now);
                in.setLong(5, now);
                return in.executeUpdate();
            }
        });
    }

    // ---- lookups ------------------------------------------------------------------------------------------

    /** Finds a player by exact name, online first, then in the database. */
    public @NotNull CompletableFuture<Optional<Profile>> findProfile(@NotNull String name) {
        Player player = Bukkit.getPlayerExact(name);
        if (player != null) {
            return CompletableFuture.completedFuture(Optional.of(
                    new Profile(player.getUniqueId(), player.getName(), System.currentTimeMillis())));
        }
        return db.supply(c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT uuid, name, last_seen FROM basics_players WHERE name_lower = ? ORDER BY last_seen DESC LIMIT 1")) {
                ps.setString(1, name.toLowerCase(Locale.ROOT));
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next()
                            ? Optional.of(new Profile(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getLong(3)))
                            : Optional.empty();
                }
            }
        });
    }

    /** Homes of any player; served from memory when they are online. */
    public @NotNull CompletableFuture<Map<String, Position>> homesOf(@NotNull UUID id) {
        User user = online.get(id);
        if (user != null) {
            return CompletableFuture.completedFuture(Map.copyOf(user.homes));
        }
        return db.supply(c -> readHomes(c, id));
    }

    private static Map<String, Position> readHomes(Connection c, UUID id) throws SQLException {
        Map<String, Position> out = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT name, world, x, y, z, yaw, pitch FROM basics_homes WHERE uuid = ?")) {
            ps.setString(1, id.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.put(rs.getString(1), new Position(rs.getString(2), rs.getDouble(3), rs.getDouble(4),
                            rs.getDouble(5), rs.getFloat(6), rs.getFloat(7)));
                }
            }
        }
        return out;
    }

    // ---- write-through mutations --------------------------------------------------------------------------

    public void setHome(@NotNull User user, @NotNull String name, @NotNull Position pos) {
        String n = name.toLowerCase(Locale.ROOT);
        user.homes.put(n, pos);
        db.run(c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "REPLACE INTO basics_homes (uuid, name, world, x, y, z, yaw, pitch) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, user.id.toString());
                ps.setString(2, n);
                ps.setString(3, pos.world());
                ps.setDouble(4, pos.x());
                ps.setDouble(5, pos.y());
                ps.setDouble(6, pos.z());
                ps.setFloat(7, pos.yaw());
                ps.setFloat(8, pos.pitch());
                return ps.executeUpdate();
            }
        });
    }

    public boolean deleteHome(@NotNull User user, @NotNull String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (user.homes.remove(n) == null) {
            return false;
        }
        db.run(c -> {
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM basics_homes WHERE uuid = ? AND name = ?")) {
                ps.setString(1, user.id.toString());
                ps.setString(2, n);
                return ps.executeUpdate();
            }
        });
        return true;
    }

    /** Toggles ignoring; returns true if now ignoring. */
    public boolean toggleIgnore(@NotNull User user, @NotNull UUID other) {
        boolean now = user.ignored.add(other);
        if (!now) {
            user.ignored.remove(other);
        }
        db.run(c -> {
            try (PreparedStatement ps = c.prepareStatement(now
                    ? "REPLACE INTO basics_ignores (uuid, ignored) VALUES (?, ?)"
                    : "DELETE FROM basics_ignores WHERE uuid = ? AND ignored = ?")) {
                ps.setString(1, user.id.toString());
                ps.setString(2, other.toString());
                return ps.executeUpdate();
            }
        });
        return now;
    }

    public void setSocialSpy(@NotNull User user, boolean value) {
        user.socialSpy = value;
        db.run(c -> {
            try (PreparedStatement ps = c.prepareStatement("UPDATE basics_players SET social_spy = ? WHERE uuid = ?")) {
                ps.setBoolean(1, value);
                ps.setString(2, user.id.toString());
                return ps.executeUpdate();
            }
        });
    }

    /** Mutes or unmutes any known player. {@code until} 0 unmutes, Long.MAX_VALUE is permanent. */
    public @NotNull CompletableFuture<Integer> setMute(@NotNull UUID id, long until, @Nullable String reason) {
        User user = online.get(id);
        if (user != null) {
            user.muteUntil = until;
            user.muteReason = reason;
        }
        return db.supply(c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE basics_players SET mute_until = ?, mute_reason = ? WHERE uuid = ?")) {
                ps.setLong(1, until);
                ps.setString(2, reason);
                ps.setString(3, id.toString());
                return ps.executeUpdate();
            }
        });
    }

    public void setKitUsed(@NotNull User user, @NotNull String kit, long at) {
        user.kitUsage.put(kit, at);
        db.run(c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "REPLACE INTO basics_kit_usage (uuid, kit, used_at) VALUES (?, ?, ?)")) {
                ps.setString(1, user.id.toString());
                ps.setString(2, kit);
                ps.setLong(3, at);
                return ps.executeUpdate();
            }
        });
    }
}

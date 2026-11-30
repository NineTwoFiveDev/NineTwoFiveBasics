package dev.ninetwofive.basics.storage;

import dev.ninetwofive.basics.util.Position;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Server-wide named locations (spawn, warps). Loaded once at startup and kept in memory, so lookups never
 * touch the database; changes are written through in the background.
 */
public final class LocationStore {

    private final Database db;
    private final Map<String, Position> cache = new ConcurrentHashMap<>();

    public LocationStore(@NotNull Database db) {
        this.db = db;
    }

    /** Blocking load, called once during startup. */
    public void load() {
        Map<String, Position> loaded = db.supply(c -> {
            Map<String, Position> out = new java.util.HashMap<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT kind, name, world, x, y, z, yaw, pitch FROM basics_locations");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.put(key(rs.getString(1), rs.getString(2)), new Position(rs.getString(3), rs.getDouble(4),
                            rs.getDouble(5), rs.getDouble(6), rs.getFloat(7), rs.getFloat(8)));
                }
            }
            return out;
        }).join();
        cache.clear();
        cache.putAll(loaded);
    }

    public @Nullable Position get(@NotNull String kind, @NotNull String name) {
        return cache.get(key(kind, name));
    }

    public @NotNull Set<String> names(@NotNull String kind) {
        String prefix = kind + ':';
        Set<String> out = new TreeSet<>();
        for (String k : cache.keySet()) {
            if (k.startsWith(prefix)) {
                out.add(k.substring(prefix.length()));
            }
        }
        return out;
    }

    public void set(@NotNull String kind, @NotNull String name, @NotNull Position pos) {
        String n = name.toLowerCase(java.util.Locale.ROOT);
        cache.put(key(kind, n), pos);
        db.run(c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "REPLACE INTO basics_locations (kind, name, world, x, y, z, yaw, pitch) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, kind);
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

    public boolean delete(@NotNull String kind, @NotNull String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT);
        if (cache.remove(key(kind, n)) == null) {
            return false;
        }
        db.run(c -> {
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM basics_locations WHERE kind = ? AND name = ?")) {
                ps.setString(1, kind);
                ps.setString(2, n);
                return ps.executeUpdate();
            }
        });
        return true;
    }

    private static String key(String kind, String name) {
        return kind + ':' + name.toLowerCase(java.util.Locale.ROOT);
    }
}

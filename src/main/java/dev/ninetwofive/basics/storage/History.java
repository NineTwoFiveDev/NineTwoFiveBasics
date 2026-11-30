package dev.ninetwofive.basics.storage;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Staff history: punishments, warnings and notes per player. Records are written in the background; listeners
 * (such as Discord logging) are told about each new record on the thread that recorded it.
 */
public final class History {

    public enum Kind { NOTE, WARN, KICK, BAN, TEMPBAN, UNBAN, MUTE, TEMPMUTE, UNMUTE }

    public record Entry(long id, @NotNull UUID player, @NotNull String name, @NotNull Kind kind, @Nullable String reason,
                        @NotNull String actor, long created, long expires) {
    }

    private final Database db;
    private final List<Consumer<Entry>> listeners = new CopyOnWriteArrayList<>();

    public History(@NotNull Database db) {
        this.db = db;
    }

    public void listen(@NotNull Consumer<Entry> listener) {
        listeners.add(listener);
    }

    public void record(@NotNull UUID player, @NotNull String name, @NotNull Kind kind, @Nullable String reason,
                       @NotNull String actor, long expires) {
        long now = System.currentTimeMillis();
        Entry entry = new Entry(0, player, name, kind, reason, actor, now, expires);
        listeners.forEach(l -> l.accept(entry));
        db.run(c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO basics_history (uuid, name, kind, reason, actor, created, expires) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, player.toString());
                ps.setString(2, name);
                ps.setString(3, kind.name());
                ps.setString(4, reason);
                ps.setString(5, actor);
                ps.setLong(6, now);
                ps.setLong(7, expires);
                return ps.executeUpdate();
            }
        });
    }

    /** Newest first. {@code kinds} empty means all kinds. */
    public @NotNull CompletableFuture<List<Entry>> list(@NotNull UUID player, int limit, @NotNull Kind... kinds) {
        return db.supply(c -> {
            StringBuilder sql = new StringBuilder(
                    "SELECT id, uuid, name, kind, reason, actor, created, expires FROM basics_history WHERE uuid = ?");
            if (kinds.length > 0) {
                sql.append(" AND kind IN (").append("?,".repeat(kinds.length - 1)).append("?)");
            }
            sql.append(" ORDER BY created DESC, id DESC LIMIT ?");
            List<Entry> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                int i = 1;
                ps.setString(i++, player.toString());
                for (Kind k : kinds) {
                    ps.setString(i++, k.name());
                }
                ps.setInt(i, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new Entry(rs.getLong(1), UUID.fromString(rs.getString(2)), rs.getString(3),
                                Kind.valueOf(rs.getString(4)), rs.getString(5), rs.getString(6), rs.getLong(7), rs.getLong(8)));
                    }
                }
            }
            return out;
        });
    }

    /** Deletes a note by id; only notes can be removed. */
    public @NotNull CompletableFuture<Boolean> deleteNote(long id) {
        return db.supply(c -> {
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM basics_history WHERE id = ? AND kind = 'NOTE'")) {
                ps.setLong(1, id);
                return ps.executeUpdate() > 0;
            }
        });
    }
}

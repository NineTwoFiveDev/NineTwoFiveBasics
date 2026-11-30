package dev.ninetwofive.basics.user;

import dev.ninetwofive.basics.util.Position;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * In-memory state for one online player. Persistent fields are changed only through {@link UserService}, which
 * writes them through to the database off the main thread. Thread-safe so async chat can read it.
 */
public final class User {

    final UUID id;
    volatile String name;
    final long firstJoin;
    final Map<String, Position> homes = new ConcurrentHashMap<>();
    final Set<UUID> ignored = ConcurrentHashMap.newKeySet();
    final Map<String, Long> kitUsage = new ConcurrentHashMap<>();
    volatile boolean socialSpy;
    volatile long muteUntil; // 0 = not muted, Long.MAX_VALUE = permanent
    volatile @Nullable String muteReason;

    // Session-only state.
    private volatile @Nullable UUID replyTo;
    private volatile @Nullable Position back;
    private volatile boolean god;

    User(@NotNull UUID id, @NotNull String name, long firstJoin) {
        this.id = id;
        this.name = name;
        this.firstJoin = firstJoin;
    }

    public @NotNull UUID id() { return id; }
    public @NotNull String name() { return name; }
    public long firstJoin() { return firstJoin; }
    public @NotNull Map<String, Position> homes() { return java.util.Collections.unmodifiableMap(homes); }
    public boolean isIgnoring(@NotNull UUID other) { return ignored.contains(other); }
    public @NotNull Set<UUID> ignored() { return Set.copyOf(ignored); }
    public @Nullable Long kitUsedAt(@NotNull String kit) { return kitUsage.get(kit); }
    public boolean socialSpy() { return socialSpy; }

    public boolean isMuted() {
        long until = muteUntil;
        return until != 0 && until > System.currentTimeMillis();
    }

    public long muteUntil() { return muteUntil; }
    public @Nullable String muteReason() { return muteReason; }

    public @Nullable UUID replyTo() { return replyTo; }
    public void replyTo(@Nullable UUID id) { this.replyTo = id; }
    public @Nullable Position back() { return back; }
    public void back(@Nullable Position pos) { this.back = pos; }
    public boolean god() { return god; }
    public void god(boolean value) { this.god = value; }
}

package dev.ninetwofive.basics.util;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A saved location that holds the world by name, so stored homes and warps never keep a world loaded or
 * break when a world is missing.
 */
public record Position(@NotNull String world, double x, double y, double z, float yaw, float pitch) {

    public static @NotNull Position of(@NotNull Location location) {
        return new Position(location.getWorld().getName(), location.getX(), location.getY(), location.getZ(),
                location.getYaw(), location.getPitch());
    }

    /** The live location, or null if the world is not loaded. */
    public @Nullable Location toLocation() {
        World w = Bukkit.getWorld(world);
        return w == null ? null : new Location(w, x, y, z, yaw, pitch);
    }
}

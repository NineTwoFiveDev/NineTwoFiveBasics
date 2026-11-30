package dev.ninetwofive.basics.feature;

import net.luckperms.api.LuckPerms;
import net.luckperms.api.cacheddata.CachedMetaData;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** Isolates the LuckPerms API so the plugin loads fine without LuckPerms installed. */
final class LuckPermsMeta {

    private final LuckPerms api;

    private LuckPermsMeta(LuckPerms api) {
        this.api = api;
    }

    static @Nullable LuckPermsMeta create() {
        var reg = Bukkit.getServicesManager().getRegistration(LuckPerms.class);
        return reg == null ? null : new LuckPermsMeta(reg.getProvider());
    }

    private CachedMetaData meta(Player player) {
        return api.getPlayerAdapter(Player.class).getMetaData(player);
    }

    @NotNull String prefix(@NotNull Player player) {
        String s = meta(player).getPrefix();
        return s == null ? "" : s;
    }

    @NotNull String suffix(@NotNull Player player) {
        String s = meta(player).getSuffix();
        return s == null ? "" : s;
    }
}

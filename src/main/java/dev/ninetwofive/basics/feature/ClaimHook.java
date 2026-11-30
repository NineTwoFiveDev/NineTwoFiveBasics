package dev.ninetwofive.basics.feature;

import dev.ninetwofive.claimme.api.ClaimInfo;
import dev.ninetwofive.claimme.api.ClaimMeApi;
import java.util.UUID;
import org.bukkit.Location;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** Isolates the ClaimMe API so the plugin loads without ClaimMe. Created only when ClaimMe is enabled. */
final class ClaimHook {

    /** What Basics needs to know about a claim. */
    record Claim(@NotNull UUID id, @NotNull UUID owner, @NotNull String name, boolean admin) {
    }

    private final ClaimMeApi api;

    private ClaimHook(ClaimMeApi api) {
        this.api = api;
    }

    static @Nullable ClaimHook create() {
        ClaimMeApi api = ClaimMeApi.get();
        return api == null ? null : new ClaimHook(api);
    }

    /** The claim covering a location, or null if it is wilderness. */
    @Nullable Claim claimAt(@NotNull Location location) {
        ClaimInfo info = api.claimAt(location.getWorld().getUID(), location.getBlockX() >> 4, location.getBlockZ() >> 4);
        return info == null ? null : new Claim(info.id(), info.ownerId(), info.name(), info.isAdminClaim());
    }

    /** True for wilderness, the claim owner, or a player trusted in the claim. */
    boolean canAccess(@NotNull UUID player, @NotNull Location location) {
        ClaimInfo info = api.claimAt(location.getWorld().getUID(), location.getBlockX() >> 4, location.getBlockZ() >> 4);
        return info == null || info.ownerId().equals(player) || info.isTrusted(player);
    }

    boolean isTrusted(@NotNull UUID player, @NotNull Location location, @NotNull UUID claimId) {
        ClaimInfo info = api.claimAt(location.getWorld().getUID(), location.getBlockX() >> 4, location.getBlockZ() >> 4);
        return info != null && info.id().equals(claimId) && (info.ownerId().equals(player) || info.isTrusted(player));
    }
}

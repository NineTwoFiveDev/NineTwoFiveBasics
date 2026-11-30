package dev.ninetwofive.claimme.api;

import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * An immutable snapshot of one claim, taken when the {@link ClaimMeApi} call that returned it ran.
 *
 * <p>It holds no Bukkit objects and never changes after it is created, so it may be kept and read
 * from any thread. Call {@link ClaimMeApi} again for fresh data; {@link ClaimMeApi#dataVersion()}
 * tells you when anything has changed.</p>
 */
public interface ClaimInfo {

    /**
     * Returns the claim's unique id, stable across restarts.
     *
     * @return the claim id
     */
    @NotNull UUID id();

    /**
     * Returns the owning player's UUID. For admin claims this is the admin who created it.
     *
     * @return the owner's UUID
     */
    @NotNull UUID ownerId();

    /**
     * Returns the UUID of the world every chunk of this claim is in.
     *
     * @return the world's UUID
     */
    @NotNull UUID worldId();

    /**
     * Returns the claim's display name.
     *
     * @return the name
     */
    @NotNull String name();

    /**
     * Returns whether this is a server-owned admin claim.
     *
     * @return {@code true} for admin claims
     */
    boolean isAdminClaim();

    /**
     * Returns the number of chunks in the claim.
     *
     * @return the chunk count
     */
    int chunkCount();

    /**
     * Returns every chunk in the claim.
     *
     * @return an unmodifiable set of the claim's chunks
     */
    @NotNull Set<ChunkCoord> chunks();

    /**
     * Returns whether a player is the owner or a trusted member of the claim.
     *
     * @param playerId the player's UUID
     * @return {@code true} for the owner and trusted members, {@code false} for everyone else
     */
    boolean isTrusted(@NotNull UUID playerId);
}

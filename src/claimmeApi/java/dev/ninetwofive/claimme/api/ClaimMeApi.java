package dev.ninetwofive.claimme.api;

import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Read-only access to ClaimMe's claims for other plugins.
 *
 * <p>ClaimMe registers an implementation with Bukkit's {@link org.bukkit.plugin.ServicesManager} when
 * it enables and removes it when it disables. Get it with {@link #get()}, after ClaimMe has enabled
 * (declare {@code ClaimMe} in {@code depend} or {@code softdepend}).</p>
 *
 * <p><b>Threads.</b> Every method may be called from any thread, including async threads and Folia
 * region threads. Lookups read ClaimMe's in-memory index without locking or I/O.</p>
 *
 * <p><b>Coordinates.</b> Methods take chunk coordinates ({@code blockX >> 4}) and the world's UUID
 * ({@code World#getUID()}). Area queries cover a square of {@code (2 * radius + 1)²} chunks centred on
 * the given chunk; a radius of 0 checks only that chunk. Radii are clamped to
 * {@code 0..}{@link #maxQueryRadius()}.</p>
 *
 * <p><b>Compatibility.</b> Only types in {@code dev.ninetwofive.claimme.api} are supported for use by
 * other plugins. Methods are only ever added, and {@link #apiVersion()} goes up when they are.</p>
 */
public interface ClaimMeApi {

    /**
     * The API version this ClaimMe build provides.
     *
     * <ul>
     *   <li>1: chunk and area lookups.</li>
     *   <li>2: {@link #claimsOwnedBy(UUID)} and {@link #ownedChunkCount(UUID)}.</li>
     * </ul>
     */
    int API_VERSION = 2;

    /**
     * Returns the running ClaimMe API.
     *
     * @return the API, or {@code null} if ClaimMe is not installed or not enabled
     */
    static @Nullable ClaimMeApi get() {
        return Bukkit.getServicesManager().load(ClaimMeApi.class);
    }

    /**
     * Returns the API version of the running ClaimMe, so callers can check for methods added later.
     *
     * @return the API version, starting at 1
     */
    int apiVersion();

    /**
     * Returns the claim owning a chunk.
     *
     * @param worldId the world's UUID
     * @param chunkX  chunk X
     * @param chunkZ  chunk Z
     * @return a snapshot of the claim, or {@code null} if the chunk is unclaimed
     */
    @Nullable ClaimInfo claimAt(@NotNull UUID worldId, int chunkX, int chunkZ);

    /**
     * Returns whether a chunk belongs to any claim. Allocates nothing.
     *
     * @param worldId the world's UUID
     * @param chunkX  chunk X
     * @param chunkZ  chunk Z
     * @return {@code true} if the chunk is claimed
     */
    boolean isClaimed(@NotNull UUID worldId, int chunkX, int chunkZ);

    /**
     * Returns whether any claim has a chunk within {@code radius} chunks of a chunk. Allocates nothing
     * and stops at the first match.
     *
     * @param worldId     the world's UUID
     * @param chunkX      centre chunk X
     * @param chunkZ      centre chunk Z
     * @param radius      radius in chunks, clamped to {@code 0..}{@link #maxQueryRadius()}
     * @param ignoreOwner claims owned by this player are skipped; {@code null} to count every claim
     * @return {@code true} if a counted claim is in the area
     */
    boolean hasClaimWithin(@NotNull UUID worldId, int chunkX, int chunkZ, int radius, @Nullable UUID ignoreOwner);

    /**
     * Returns the distinct claims with at least one chunk within {@code radius} chunks of a chunk.
     *
     * @param worldId the world's UUID
     * @param chunkX  centre chunk X
     * @param chunkZ  centre chunk Z
     * @param radius  radius in chunks, clamped to {@code 0..}{@link #maxQueryRadius()}
     * @return an unmodifiable set of claim snapshots, empty if none
     */
    @NotNull Set<ClaimInfo> claimsNear(@NotNull UUID worldId, int chunkX, int chunkZ, int radius);

    /**
     * Returns every claim a player owns, in any world. Admin claims count for the admin who created them.
     *
     * <p>Added in API version 2. Check {@link #apiVersion()} {@code >= 2} before calling it against an
     * older ClaimMe.</p>
     *
     * @param ownerId the player's UUID
     * @return an unmodifiable set of claim snapshots, empty if they own none
     */
    @NotNull Set<ClaimInfo> claimsOwnedBy(@NotNull UUID ownerId);

    /**
     * Returns how many chunks a player owns across all their claims, in any world. Allocates nothing.
     *
     * <p>Added in API version 2. Check {@link #apiVersion()} {@code >= 2} before calling it against an
     * older ClaimMe.</p>
     *
     * @param ownerId the player's UUID
     * @return the total chunk count, 0 if they own no claims
     */
    int ownedChunkCount(@NotNull UUID ownerId);

    /**
     * Returns the largest radius area queries accept. Larger values are clamped to it.
     *
     * @return the maximum radius in chunks
     */
    int maxQueryRadius();

    /**
     * Returns a number that changes whenever any claim is created, deleted, resized, transferred or has
     * its trust changed. Compare it with an earlier value to know whether cached results are stale.
     *
     * @return the current data version
     */
    long dataVersion();
}

package dev.ninetwofive.claimme.api;

/**
 * A chunk position within a world. Chunk coordinates are block coordinates shifted right by four
 * ({@code blockX >> 4}).
 *
 * @param x chunk X
 * @param z chunk Z
 */
public record ChunkCoord(int x, int z) {
}

// `LightTable.java`: The light sources of one world
// The main thread changes them, and the light thread of the server reads them at the same time
package com.entitylight;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class LightTable {
    private final Level level;

    // Chunk position -> block position -> light level
    private final Map<Long, Map<BlockPos, Integer>> chunks = new ConcurrentHashMap<>();

    public LightTable(Level level) {
        this.level = level;
    }

    /**
     * Get the light level that entities emit from a block
     * <br>Called very often by the light engine
     * @return the light level if there is a light source, 0 if not
     */
    public int get(BlockPos pos) {
        // Most worlds and chunks do not have any light source
        if (chunks.isEmpty()) {
            return 0;
        }
        Map<BlockPos, Integer> chunk = chunks.get(chunkKey(pos));
        if (chunk == null) {
            return 0;
        }

        Integer brightness = chunk.get(pos);
        return brightness == null ? 0 : brightness;
    }

    /**
     * Change the light level that entities emit from a block, 0 removes the light source
     * <br>This does not change the light itself, call `update` afterwards
     */
    public void set(BlockPos pos, int brightness) {
        long key = chunkKey(pos);
        if (brightness > 0) {
            chunks.computeIfAbsent(key, k -> new ConcurrentHashMap<>()).put(pos, brightness);
            return;
        }

        Map<BlockPos, Integer> chunk = chunks.get(key);
        if (chunk != null) {
            chunk.remove(pos);
            if (chunk.isEmpty()) {
                chunks.remove(key);
            }
        }
    }

    /**
     * Let the light engine calculate the light of a block again
     * <br>It does this a bit later, on the server even on another thread. Nothing happens if the chunk is not loaded
     */
    public void update(BlockPos pos) {
        level.getChunkSource().getLightEngine().checkBlock(pos);
    }

    /**
     * Get all light sources of a chunk
     * @return the light level of each block, empty if there are none
     */
    public Map<BlockPos, Integer> getLights(ChunkPos pos) {
        Map<BlockPos, Integer> chunk = chunks.get(pos.toLong());
        return chunk == null ? Collections.emptyMap() : new HashMap<>(chunk);
    }

    /**
     * Remove all light sources
     * @return the blocks that had a light source, their light has to be updated
     */
    public Set<BlockPos> clear() {
        Set<BlockPos> blocks = new HashSet<>();
        for (Map<BlockPos, Integer> chunk : chunks.values()) {
            blocks.addAll(chunk.keySet());
        }
        chunks.clear();
        return blocks;
    }

    /**
     * Forget all light sources of a chunk without changing its light, for chunks that are unloaded
     */
    public void forgetChunk(ChunkPos pos) {
        chunks.remove(pos.toLong());
    }

    /**
     * Helper to get the key of the chunk in which a block is
     */
    private static long chunkKey(BlockPos pos) {
        return ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
    }
}

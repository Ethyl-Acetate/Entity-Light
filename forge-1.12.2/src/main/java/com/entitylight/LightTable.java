// `LightTable.java`: The light sources of one world, and the blocks whose light has to be calculated again
package com.entitylight;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

public final class LightTable {
    // The distance in which Minecraft needs all chunks to be loaded, otherwise it ignores the light update
    private static final int UPDATE_RADIUS = 16;

    private final World world;

    // Chunk position -> block position -> light level
    private final Long2ObjectOpenHashMap<Map<BlockPos, Integer>> chunks = new Long2ObjectOpenHashMap<>();

    // The blocks that still have to be updated
    private final Set<BlockPos> pending = new LinkedHashSet<>();

    // The blocks whose light source was removed before we knew it, the chunks around them can still contain its light
    private final Set<BlockPos> unknown = new HashSet<>();

    public LightTable(World world) {
        this.world = world;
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

        Integer level = chunk.get(pos);
        return level == null ? 0 : level;
    }

    /**
     * Change the light level that entities emit from a block, 0 removes the light source
     */
    public void set(BlockPos pos, int level) {
        int previous = get(pos);
        store(pos, level);

        // The light is saved together with the chunk, so there is usually nothing to do for loaded entities.
        // Do not ask the world for the saved light, as other light engines could let it return the light of the source
        if (level < previous || level > world.getChunk(pos).getLightFor(EnumSkyBlock.BLOCK, pos)) {
            pending.add(pos);
        }
    }

    /**
     * Change the light level without changing the light, for entities that are unloaded
     */
    public void store(BlockPos pos, int level) {
        Map<BlockPos, Integer> chunk = chunks.get(chunkKey(pos));
        if (level > 0) {
            if (chunk == null) {
                chunk = new HashMap<>();
                chunks.put(chunkKey(pos), chunk);
            }
            chunk.put(pos, level);
        } else if (chunk != null) {
            chunk.remove(pos);
            if (chunk.isEmpty()) {
                chunks.remove(chunkKey(pos));
            }
        }
    }

    /**
     * Get all light sources of a chunk
     * @return the light level of each block, empty if there are none
     */
    public Map<BlockPos, Integer> getLights(int chunkX, int chunkZ) {
        Map<BlockPos, Integer> chunk = chunks.get(ChunkPos.asLong(chunkX, chunkZ));
        return chunk == null ? Collections.emptyMap() : new HashMap<>(chunk);
    }

    /**
     * Update the light of a chunk that was just loaded
     */
    public void checkChunk(int chunkX, int chunkZ) {
        pending.addAll(getLights(chunkX, chunkZ).keySet());
    }

    /**
     * Forget all light sources of a chunk without changing its light, for chunks that are unloaded
     */
    public void forgetChunk(int chunkX, int chunkZ) {
        chunks.remove(ChunkPos.asLong(chunkX, chunkZ));
    }

    /**
     * Calculate the light of all changed blocks, has to be called once per tick
     * <br>Blocks close to chunks that are not loaded yet have to wait
     */
    public void update() {
        updateUnknown();
        // Add new light before removing old light. If an entity moves, most blocks around it stay bright this way,
        // otherwise all of them would become dark first, which costs more time
        update(true);
        update(false);
    }

    /**
     * Remove all light of a light source that is already gone, even if we never had it
     * <br>Call `update` afterwards
     */
    public void clean(BlockPos pos) {
        unknown.add(pos);
    }

    /**
     * Remove the light of unknown light sources as soon as the chunks around them are loaded
     */
    private void updateUnknown() {
        Iterator<BlockPos> iterator = unknown.iterator();
        while (iterator.hasNext()) {
            BlockPos pos = iterator.next();
            // The chunk is gone, or there is a new light source
            if (!world.isBlockLoaded(pos, false) || get(pos) > 0) {
                iterator.remove();
                continue;
            }

            if (world.isAreaLoaded(pos, UPDATE_RADIUS, false)) {
                // The block itself can already be dark, but Minecraft only removes light that starts at a bright block.
                // That's why we turn on the light source for a moment
                store(pos, 15);
                world.checkLightFor(EnumSkyBlock.BLOCK, pos);
                // Other light engines like Alfheim wait until somebody asks for the light, so ask before turning it off again
                world.getChunk(pos).getLightFor(EnumSkyBlock.BLOCK, pos);
                store(pos, 0);
                world.checkLightFor(EnumSkyBlock.BLOCK, pos);
                iterator.remove();
            }
        }
    }

    /**
     * Calculate the light of the changed blocks that have a light source, or of those that do not have one
     */
    private void update(boolean hasSource) {
        Iterator<BlockPos> iterator = pending.iterator();
        while (iterator.hasNext()) {
            BlockPos pos = iterator.next();
            if (get(pos) > 0 != hasSource) {
                continue;
            }

            // The chunk is gone, its light will be checked when the entity is loaded again
            if (!world.isBlockLoaded(pos, false)) {
                iterator.remove();
                continue;
            }

            // It would be ignored because of the chunks around it, then try it again in the next tick
            if (world.isAreaLoaded(pos, UPDATE_RADIUS, false)) {
                world.checkLightFor(EnumSkyBlock.BLOCK, pos);
                iterator.remove();
            }
        }
    }

    /**
     * Helper to get the key of the chunk in which a block is
     */
    private static long chunkKey(BlockPos pos) {
        return ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
    }
}

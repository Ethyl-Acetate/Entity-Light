// `LightTable.java`: The light sources of one world, and the blocks whose light has to be calculated again
package com.entitylight;

import net.minecraft.util.LongHashMap;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.chunk.EmptyChunk;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

public final class LightTable {
    // The distance in which Minecraft needs all chunks to be loaded, otherwise it ignores the light update
    private static final int UPDATE_RADIUS = 17;

    private final World world;

    // Chunk position -> position inside of the chunk -> light level
    private final LongHashMap chunks = new LongHashMap();

    // The blocks that still have to be updated
    private final Set<LightPos> pending = new LinkedHashSet<>();

    public LightTable(World world) {
        this.world = world;
    }

    /**
     * Get the light level that entities emit from a block
     * <br>Called very often by the light engine
     * @return the light level if there is a light source, 0 if not
     */
    public int get(int x, int y, int z) {
        // Most worlds and chunks do not have any light source
        if (chunks.getNumHashElements() == 0) {
            return 0;
        }
        Map<Integer, Integer> chunk = getChunk(x >> 4, z >> 4);
        if (chunk == null) {
            return 0;
        }

        Integer level = chunk.get(index(x, y, z));
        return level == null ? 0 : level;
    }

    /**
     * Change the light level that entities emit from a block, 0 removes the light source
     */
    public void set(int x, int y, int z, int level) {
        int previous = get(x, y, z);
        store(x, y, z, level);

        // The light is saved together with the chunk, so there is usually nothing to do for loaded entities
        if (level < previous || level > getSavedLight(x, y, z)) {
            pending.add(new LightPos(x, y, z));
        }
    }

    /**
     * Change the light level without changing the light, for entities that are unloaded
     */
    public void store(int x, int y, int z, int level) {
        Map<Integer, Integer> chunk = getChunk(x >> 4, z >> 4);
        if (level > 0) {
            if (chunk == null) {
                chunk = new HashMap<>();
                chunks.add(ChunkCoordIntPair.chunkXZ2Int(x >> 4, z >> 4), chunk);
            }
            chunk.put(index(x, y, z), level);
        } else if (chunk != null) {
            chunk.remove(index(x, y, z));
            if (chunk.isEmpty()) {
                forgetChunk(x >> 4, z >> 4);
            }
        }
    }

    /**
     * Get all light sources of a chunk
     * @return the light level of each block, empty if there are none
     */
    public Map<LightPos, Integer> getLights(int chunkX, int chunkZ) {
        Map<LightPos, Integer> lights = new HashMap<>();
        Map<Integer, Integer> chunk = getChunk(chunkX, chunkZ);
        if (chunk != null) {
            for (Map.Entry<Integer, Integer> light : chunk.entrySet()) {
                int index = light.getKey();
                lights.put(new LightPos(chunkX << 4 | index & 15, index >> 8, chunkZ << 4 | index >> 4 & 15), light.getValue());
            }
        }
        return lights;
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
        chunks.remove(ChunkCoordIntPair.chunkXZ2Int(chunkX, chunkZ));
    }

    /**
     * Calculate the light of all changed blocks, has to be called once per tick
     * <br>Blocks close to chunks that are not loaded yet have to wait
     */
    public void update() {
        // Add new light before removing old light. If an entity moves, most blocks around it stay bright this way,
        // otherwise all of them would become dark first, which costs more time
        update(true);
        update(false);
    }

    /**
     * Calculate the light of the changed blocks that have a light source, or of those that do not have one
     */
    private void update(boolean hasSource) {
        Iterator<LightPos> iterator = pending.iterator();
        while (iterator.hasNext()) {
            LightPos pos = iterator.next();
            if (get(pos.x, pos.y, pos.z) > 0 != hasSource) {
                continue;
            }

            // The chunk is gone, its light will be checked when the entity is loaded again
            if (!isLoaded(pos)) {
                iterator.remove();
                continue;
            }

            // Returns false if it was ignored because of the chunks around it, then try it again in the next tick
            if (world.doChunksNearChunkExist(pos.x, pos.y, pos.z, UPDATE_RADIUS)) {
                world.updateLightByType(EnumSkyBlock.Block, pos.x, pos.y, pos.z);
                iterator.remove();
            }
        }
    }

    /**
     * Returns the number of blocks that are waiting for an update
     */
    public int getPendingCount() {
        return pending.size();
    }

    /**
     * Get the light level that is really saved for a block
     * <br>Do not ask the world, as Lumi and ArchaicFix let it return the light of the source before it was spread
     */
    private int getSavedLight(int x, int y, int z) {
        return world.getChunkFromBlockCoords(x, z).getSavedLightValue(EnumSkyBlock.Block, x & 15, y, z & 15);
    }

    /**
     * Get the light sources of a chunk
     * @return the light levels if there are any, null if not
     */
    @SuppressWarnings("unchecked")
    private Map<Integer, Integer> getChunk(int chunkX, int chunkZ) {
        return (Map<Integer, Integer>) chunks.getValueByKey(ChunkCoordIntPair.chunkXZ2Int(chunkX, chunkZ));
    }

    /**
     * Check if the chunk of a block is loaded
     * <br>The client claims that all chunks exist, but returns an empty one for those it does not know
     */
    private boolean isLoaded(LightPos pos) {
        return world.blockExists(pos.x, pos.y, pos.z) &&
                !(world.getChunkFromBlockCoords(pos.x, pos.z) instanceof EmptyChunk);
    }

    /**
     * Helper to pack the position inside of a chunk into one number
     */
    private static int index(int x, int y, int z) {
        return y << 8 | (z & 15) << 4 | x & 15;
    }
}

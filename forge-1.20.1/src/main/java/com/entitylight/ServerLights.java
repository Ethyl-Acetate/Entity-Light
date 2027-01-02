// `ServerLights.java`: Watches the entities of one server world, and tells the light table and the players what changed
package com.entitylight;

import com.entitylight.api.EntityLights;
import com.entitylight.api.LightProvider;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.network.PacketDistributor;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.LockSupport;

public final class ServerLights {
    // The longest time to wait for the light thread when the server stops, in milliseconds
    private static final long STOP_TIMEOUT = 2000;

    // How long we remember removed light sources, in ticks. The light thread is much faster than that
    private static final int REMOVED_TIME = 40;

    private final ServerLevel level;
    private final LightTable table;

    // All loaded entities with a light provider, and the light they emitted in the last tick
    // Minecraft treats entities with the same ID as equal, and a respawned player gets the ID of the dead one,
    // that's why we compare the objects themselves
    private final Map<Entity, Map<BlockPos, Integer>> entities = new IdentityHashMap<>();

    // Several entities can share a block, like two paintings in a corner
    private final Map<BlockPos, Map<Entity, Integer>> sources = new HashMap<>();

    // The positions of all loaded chunks. Do not use `getChunkNow` to check this in each tick, as it also fills the cache
    // of Minecraft. Then Minecraft does not notice that a player still needs the chunk, and starts to unload it.
    // If the game is closed at this moment, it can hang forever
    private final Set<Long> loadedChunks = new HashSet<>();

    // The blocks whose light has to be updated. Some of them wait for their chunk, as players can arrive before it
    private final Set<BlockPos> pending = new HashSet<>();

    // The blocks that lost their light source a moment ago, and the time when this happened
    private final Map<BlockPos, Long> removed = new HashMap<>();

    public ServerLights(ServerLevel level) {
        this.level = level;
        this.table = ((LightHolder) level).entitylight$getTable();
    }

    /**
     * Start watching an entity if it can emit light
     */
    public void add(Entity entity) {
        if (!entities.containsKey(entity) && EntityLights.find(entity) != null) {
            entities.put(entity, Collections.emptyMap());
        }
    }

    /**
     * Stop watching a player and remove the light at once
     */
    public void remove(ServerPlayer player) {
        Map<BlockPos, Integer> lights = entities.remove(player);
        if (lights == null) {
            return;
        }

        Map<BlockPos, Integer> changes = new HashMap<>();
        move(player, lights, Collections.emptyMap(), changes);
        apply(changes);
        // Dead players do not belong to the world anymore, but they still see it
        send(player, changes);
    }

    /**
     * Remember a chunk that was just loaded
     */
    public void load(ChunkPos pos) {
        loadedChunks.add(pos.toLong());
    }

    /**
     * Forget a chunk that is unloaded
     */
    public void unload(ChunkPos pos) {
        loadedChunks.remove(pos.toLong());
    }

    /**
     * Update the light of all entities, has to be called once per tick
     */
    public void tick() {
        Map<BlockPos, Integer> changes = new HashMap<>();

        Iterator<Map.Entry<Entity, Map<BlockPos, Integer>>> iterator = entities.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Entity, Map<BlockPos, Integer>> entry = iterator.next();
            Entity entity = entry.getKey();

            // Check if the entity is still in the world
            if (entity.getRemovalReason() == Entity.RemovalReason.UNLOADED_TO_CHUNK) {
                // No, but only because its chunk was unloaded. The light stays in the chunk, and the entity adds itself again later
                unload(entity, entry.getValue());
                iterator.remove();
            } else if (isGone(entity)) {
                // No, it died or went to another dimension, so remove its light
                move(entity, entry.getValue(), Collections.emptyMap(), changes);
                iterator.remove();
            } else {
                // Yes, then check if the light changed
                Map<BlockPos, Integer> current = collect(entity);
                if (!current.equals(entry.getValue())) {
                    move(entity, entry.getValue(), current, changes);
                    entry.setValue(current);
                }
            }
        }

        apply(changes);
        update();
        removed.values().removeIf(time -> level.getGameTime() - time > REMOVED_TIME);
    }

    /**
     * Remove the light of players before the world is saved for the last time
     * <br>They are not part of a chunk, so nobody would remove their light if they do not come back
     */
    public void stop() {
        Map<BlockPos, Integer> previous = new HashMap<>();
        Map<BlockPos, Integer> changes = new HashMap<>();
        for (Map.Entry<Entity, Map<BlockPos, Integer>> entry : entities.entrySet()) {
            if (entry.getKey().isRemoved() || entry.getKey() instanceof Player) {
                previous.putAll(entry.getValue());
                move(entry.getKey(), entry.getValue(), Collections.emptyMap(), changes);
                entry.setValue(Collections.emptyMap());
            }
        }
        apply(changes);

        // The light thread needs a moment, and Minecraft does not wait for it before saving the chunks
        long end = Util.getMillis() + STOP_TIMEOUT;
        for (Map.Entry<BlockPos, Integer> light : previous.entrySet()) {
            waitForLight(light.getKey(), light.getValue(), end);
        }
    }

    /**
     * Send all light sources of a chunk to a player who just received this chunk
     */
    public void sendChunk(ServerPlayer player, ChunkPos pos) {
        Map<BlockPos, Integer> lights = new HashMap<>(table.getLights(pos));
        // The chunk could still contain the light of these blocks if the light thread was not fast enough
        // Light also reaches the chunks next to it, and the client could have received them at another time
        for (BlockPos block : removed.keySet()) {
            if (Math.abs((block.getX() >> 4) - pos.x) <= 1 && Math.abs((block.getZ() >> 4) - pos.z) <= 1) {
                lights.putIfAbsent(block, 0);
            }
        }
        send(player, lights);
    }

    /**
     * Wait until the light of a removed light source is gone
     */
    private void waitForLight(BlockPos pos, int previous, long end) {
        // Check if something else shines there as well
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null || level.getBlockState(pos).getLightEmission(level, pos) >= previous) {
            return;
        }

        while (getSavedLight(pos) >= previous && Util.getMillis() < end) {
            // This also wakes up the light thread
            level.getChunkSource().pollTask();
            LockSupport.parkNanos(100000);
        }
        chunk.setUnsaved(true);
    }

    /**
     * Get the light level that would be saved for a block
     */
    private int getSavedLight(BlockPos pos) {
        DataLayer light = level.getChunkSource().getLightEngine().getLayerListener(LightLayer.BLOCK).getDataLayerData(SectionPos.of(pos));
        return light == null ? 0 : light.get(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
    }

    /**
     * Check if an entity is not part of this world anymore
     */
    private boolean isGone(Entity entity) {
        if (entity.isRemoved() || entity.level() != level) {
            return true;
        }
        // Minecraft ignores new entities if their ID is already used, so they never become a part of the world
        Entity known = level.getEntity(entity.getUUID());
        return known != null && known != entity;
    }

    /**
     * Change the light sources, update the light and inform the players
     */
    private void apply(Map<BlockPos, Integer> changes) {
        if (changes.isEmpty()) {
            return;
        }

        // Change all light sources first, as the light thread could already read them
        for (Map.Entry<BlockPos, Integer> change : changes.entrySet()) {
            table.set(change.getKey(), change.getValue());
            if (change.getValue() == 0) {
                removed.put(change.getKey(), level.getGameTime());
            } else {
                removed.remove(change.getKey());
            }
        }
        pending.addAll(changes.keySet());
        update();
        sendChanges(changes);
    }

    /**
     * Update the light of all changed blocks whose chunk is loaded
     */
    private void update() {
        Iterator<BlockPos> iterator = pending.iterator();
        while (iterator.hasNext()) {
            BlockPos pos = iterator.next();
            if (loadedChunks.contains(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4))) {
                table.update(pos);
                iterator.remove();
            } else if (table.get(pos) == 0) {
                // The entity is gone as well, so there is nothing to wait for
                iterator.remove();
            }
        }
    }

    /**
     * Ask the provider for the light of an entity
     */
    private static Map<BlockPos, Integer> collect(Entity entity) {
        Map<BlockPos, Integer> lights = new HashMap<>();
        LightProvider<Entity> provider = EntityLights.find(entity);
        provider.addLights(entity, (x, y, z, brightness) -> {
            // There is no light outside of the world
            if (brightness <= 0 || entity.level().isOutsideBuildHeight(y)) {
                return;
            }
            lights.merge(new BlockPos(x, y, z), Math.min(brightness, 15), Math::max);
        });
        return lights;
    }

    /**
     * Replace the light of an entity, and remember the new light level of each block that changed
     */
    private void move(Entity entity, Map<BlockPos, Integer> from, Map<BlockPos, Integer> to, Map<BlockPos, Integer> changes) {
        forget(entity, from);
        for (Map.Entry<BlockPos, Integer> light : to.entrySet()) {
            sources.computeIfAbsent(light.getKey(), k -> new IdentityHashMap<>()).put(entity, light.getValue());
        }

        for (BlockPos pos : from.keySet()) {
            changes.put(pos, getLevel(pos));
        }
        for (BlockPos pos : to.keySet()) {
            changes.put(pos, getLevel(pos));
        }
    }

    /**
     * Remove the light sources of an unloaded entity, but do not change the light
     */
    private void unload(Entity entity, Map<BlockPos, Integer> lights) {
        forget(entity, lights);
        for (BlockPos pos : lights.keySet()) {
            table.set(pos, getLevel(pos));
        }
    }

    /**
     * Remove an entity from the light sources
     */
    private void forget(Entity entity, Map<BlockPos, Integer> lights) {
        for (BlockPos pos : lights.keySet()) {
            Map<Entity, Integer> owners = sources.get(pos);
            owners.remove(entity);
            if (owners.isEmpty()) {
                sources.remove(pos);
            }
        }
    }

    /**
     * Get the light level of a block, the brightest entity wins
     */
    private int getLevel(BlockPos pos) {
        Map<Entity, Integer> owners = sources.get(pos);
        return owners == null ? 0 : Collections.max(owners.values());
    }

    /**
     * Send the changed blocks to all players who know the chunk, no matter if they can see the entity
     */
    private void sendChanges(Map<BlockPos, Integer> changes) {
        // Collect the blocks of each chunk
        Map<ChunkPos, Map<BlockPos, Integer>> chunks = new HashMap<>();
        for (Map.Entry<BlockPos, Integer> change : changes.entrySet()) {
            chunks.computeIfAbsent(new ChunkPos(change.getKey()), k -> new HashMap<>()).put(change.getKey(), change.getValue());
        }

        for (Map.Entry<ChunkPos, Map<BlockPos, Integer>> chunk : chunks.entrySet()) {
            level.getChunkSource().chunkMap.getPlayers(chunk.getKey(), false).forEach(player -> send(player, chunk.getValue()));
        }
    }

    /**
     * Helper to send light sources to one player
     */
    private static void send(ServerPlayer player, Map<BlockPos, Integer> lights) {
        if (!lights.isEmpty()) {
            EntityLight.NETWORK.send(PacketDistributor.PLAYER.with(() -> player), new LightMessage(lights));
        }
    }
}

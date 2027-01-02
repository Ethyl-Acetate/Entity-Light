// `ServerLights.java`: Watches the entities of one server world, and tells the light table and the players what changed
package com.entitylight;

import com.entitylight.api.EntityLights;
import com.entitylight.api.LightProvider;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

public final class ServerLights {
    // How long we remember removed light sources, in ticks
    private static final int REMOVED_TIME = 40;

    private final WorldServer world;
    private final LightTable table;

    // All loaded entities with a light provider, and the light they emitted in the last tick
    // Minecraft treats entities with the same ID as equal, and a respawned player gets the ID of the dead one,
    // that's why we compare the objects themselves
    private final Map<Entity, Map<BlockPos, Integer>> entities = new IdentityHashMap<>();

    // Several entities can share a block, like two paintings in a corner
    private final Map<BlockPos, Map<Entity, Integer>> sources = new HashMap<>();

    // The blocks that lost their light source a short time ago, and when this happened
    private final Map<BlockPos, Long> removed = new HashMap<>();

    public ServerLights(WorldServer world) {
        this.world = world;
        this.table = ((LightHolder) world).entitylight$getTable();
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
     * Stop watching an entity and remove its light at once
     */
    public void remove(Entity entity) {
        Map<BlockPos, Integer> lights = entities.remove(entity);
        if (lights == null) {
            return;
        }

        Map<BlockPos, Integer> changes = new HashMap<>();
        move(entity, lights, Collections.emptyMap(), changes);
        apply(changes);
        sendChanges(changes);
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
            boolean removed = entity.isDead || world.getEntityByID(entity.getEntityId()) != entity;
            if (removed && !isUnloaded(entity)) {
                // No, it died or went to another dimension, so remove its light
                move(entity, entry.getValue(), Collections.emptyMap(), changes);
                iterator.remove();
            } else if (removed) {
                // No, but only because its chunk was unloaded. Keep the light, the entity adds itself again later
                forget(entity, entry.getValue());
                for (BlockPos pos : entry.getValue().keySet()) {
                    table.store(pos, getLevel(pos));
                }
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
        if (!changes.isEmpty()) {
            sendChanges(changes);
        }
        removed.values().removeIf(time -> world.getTotalWorldTime() - time > REMOVED_TIME);
    }

    /**
     * Remove the light of players before the world is saved for the last time
     * <br>They are not part of a chunk, so nobody would remove their light if they do not come back
     */
    public void stop() {
        Map<BlockPos, Integer> changes = new HashMap<>();
        for (Map.Entry<Entity, Map<BlockPos, Integer>> entry : entities.entrySet()) {
            if (entry.getKey().isDead || !isSavedInChunk(entry.getKey())) {
                move(entry.getKey(), entry.getValue(), Collections.emptyMap(), changes);
                entry.setValue(Collections.emptyMap());
            }
        }
        apply(changes);
    }

    /**
     * Send all light sources of a chunk to a player who just received this chunk
     */
    public void sendChunk(EntityPlayerMP player, int chunkX, int chunkZ) {
        Map<BlockPos, Integer> lights = new HashMap<>(table.getLights(chunkX, chunkZ));
        // Light also reaches the chunks next to it, and the player could have received them before the light was removed
        for (BlockPos block : removed.keySet()) {
            if (Math.abs((block.getX() >> 4) - chunkX) <= 1 && Math.abs((block.getZ() >> 4) - chunkZ) <= 1) {
                lights.putIfAbsent(block, 0);
            }
        }
        if (!lights.isEmpty()) {
            EntityLight.NETWORK.sendTo(new LightMessage(world.provider.getDimension(), lights), player);
        }
    }

    /**
     * Check if a removed entity is only gone because its chunk was unloaded
     */
    private boolean isUnloaded(Entity entity) {
        return !entity.isDead && isSavedInChunk(entity) &&
                !world.getChunkProvider().chunkExists(entity.chunkCoordX, entity.chunkCoordZ);
    }

    /**
     * Check if an entity is saved together with its chunk, this is not the case for players
     */
    private static boolean isSavedInChunk(Entity entity) {
        return EntityList.getKey(entity) != null;
    }

    /**
     * Change the light sources and update the light
     */
    private void apply(Map<BlockPos, Integer> changes) {
        for (Map.Entry<BlockPos, Integer> change : changes.entrySet()) {
            BlockPos pos = change.getKey();
            table.set(pos, change.getValue());
            if (change.getValue() == 0) {
                removed.put(pos, world.getTotalWorldTime());
            } else {
                removed.remove(pos);
            }
        }
        table.update();
    }

    /**
     * Ask the provider for the light of an entity
     */
    private static Map<BlockPos, Integer> collect(Entity entity) {
        Map<BlockPos, Integer> lights = new HashMap<>();
        LightProvider<Entity> provider = EntityLights.find(entity);
        provider.addLights(entity, (x, y, z, level) -> {
            // There is no light outside of the world
            if (level <= 0 || y < 0 || y > 255) {
                return;
            }
            BlockPos pos = new BlockPos(x, y, z);
            Integer previous = lights.get(pos);
            if (previous == null || previous < level) {
                lights.put(pos, Math.min(level, 15));
            }
        });
        return lights;
    }

    /**
     * Replace the light of an entity, and remember the new light level of each block that changed
     */
    private void move(Entity entity, Map<BlockPos, Integer> from, Map<BlockPos, Integer> to, Map<BlockPos, Integer> changes) {
        forget(entity, from);
        for (Map.Entry<BlockPos, Integer> light : to.entrySet()) {
            Map<Entity, Integer> owners = sources.get(light.getKey());
            if (owners == null) {
                owners = new IdentityHashMap<>();
                sources.put(light.getKey(), owners);
            }
            owners.put(entity, light.getValue());
        }

        for (BlockPos pos : from.keySet()) {
            changes.put(pos, getLevel(pos));
        }
        for (BlockPos pos : to.keySet()) {
            changes.put(pos, getLevel(pos));
        }
    }

    /**
     * Remove the light sources of an entity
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
        for (EntityPlayer entity : new ArrayList<>(world.playerEntities)) {
            EntityPlayerMP player = (EntityPlayerMP) entity;
            Map<BlockPos, Integer> visible = new HashMap<>();
            for (Map.Entry<BlockPos, Integer> change : changes.entrySet()) {
                BlockPos pos = change.getKey();
                if (world.getPlayerChunkMap().isPlayerWatchingChunk(player, pos.getX() >> 4, pos.getZ() >> 4)) {
                    visible.put(pos, change.getValue());
                }
            }
            if (!visible.isEmpty()) {
                EntityLight.NETWORK.sendTo(new LightMessage(world.provider.getDimension(), visible), player);
            }
        }
    }
}

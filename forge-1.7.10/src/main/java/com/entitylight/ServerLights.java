// `ServerLights.java`: Watches the entities of one server world, and tells the light table and the players what changed
package com.entitylight;

import com.entitylight.api.EntityLights;
import com.entitylight.api.LightProvider;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.WorldServer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

public final class ServerLights {
    private final WorldServer world;
    private final LightTable table;

    // All loaded entities with a light provider, and the light they emitted in the last tick
    // Minecraft treats entities with the same ID as equal, and a respawned player gets the ID of the dead one,
    // that's why we compare the objects themselves
    private final Map<Entity, Map<LightPos, Integer>> entities = new IdentityHashMap<>();

    // Several entities can share a block, like two paintings in a corner
    private final Map<LightPos, Map<Entity, Integer>> sources = new HashMap<>();

    public ServerLights(WorldServer world) {
        this.world = world;
        this.table = ((LightHolder) world).entitylight$getTable();
    }

    /**
     * Start watching an entity if it can emit light
     */
    public void add(Entity entity) {
        if (!entities.containsKey(entity) && EntityLights.find(entity) != null) {
            entities.put(entity, Collections.<LightPos, Integer>emptyMap());
        }
    }

    /**
     * Update the light of all entities, has to be called once per tick
     */
    public void tick() {
        Map<LightPos, Integer> changes = new HashMap<>();

        Iterator<Map.Entry<Entity, Map<LightPos, Integer>>> iterator = entities.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Entity, Map<LightPos, Integer>> entry = iterator.next();
            Entity entity = entry.getKey();

            // Check if the entity is still in the world
            boolean removed = entity.isDead || world.getEntityByID(entity.getEntityId()) != entity;
            if (removed && !isUnloaded(entity)) {
                // No, it died or went to another dimension, so remove its light
                move(entity, entry.getValue(), Collections.<LightPos, Integer>emptyMap(), changes);
                iterator.remove();
            } else if (removed) {
                // No, but only because its chunk was unloaded. Keep the light, the entity adds itself again later
                forget(entity, entry.getValue());
                for (LightPos pos : entry.getValue().keySet()) {
                    table.store(pos.x, pos.y, pos.z, getLevel(pos));
                }
                iterator.remove();
            } else {
                // Yes, then check if the light changed
                Map<LightPos, Integer> current = collect(entity);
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
    }

    /**
     * Remove the light of players before the world is saved for the last time
     * <br>They are not part of a chunk, so nobody would remove their light if they do not come back
     */
    public void stop() {
        Map<LightPos, Integer> changes = new HashMap<>();
        for (Map.Entry<Entity, Map<LightPos, Integer>> entry : entities.entrySet()) {
            if (entry.getKey().isDead || !isSavedInChunk(entry.getKey())) {
                move(entry.getKey(), entry.getValue(), Collections.<LightPos, Integer>emptyMap(), changes);
                entry.setValue(Collections.<LightPos, Integer>emptyMap());
            }
        }
        apply(changes);
    }

    /**
     * Send all light sources of a chunk to a player who just received this chunk
     */
    public void sendChunk(EntityPlayerMP player, int chunkX, int chunkZ) {
        Map<LightPos, Integer> lights = table.getLights(chunkX, chunkZ);
        if (!lights.isEmpty()) {
            EntityLight.NETWORK.sendTo(new LightMessage(world.provider.dimensionId, lights), player);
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
        return EntityList.getEntityString(entity) != null;
    }

    /**
     * Change the light sources and update the light
     */
    private void apply(Map<LightPos, Integer> changes) {
        for (Map.Entry<LightPos, Integer> change : changes.entrySet()) {
            LightPos pos = change.getKey();
            table.set(pos.x, pos.y, pos.z, change.getValue());
        }
        table.update();
    }

    /**
     * Ask the provider for the light of an entity
     */
    private static Map<LightPos, Integer> collect(Entity entity) {
        Map<LightPos, Integer> lights = new HashMap<>();
        LightProvider<Entity> provider = EntityLights.find(entity);
        provider.addLights(entity, (x, y, z, level) -> {
            // There is no light outside of the world
            if (level <= 0 || y < 0 || y > 255) {
                return;
            }
            LightPos pos = new LightPos(x, y, z);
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
    private void move(Entity entity, Map<LightPos, Integer> from, Map<LightPos, Integer> to, Map<LightPos, Integer> changes) {
        forget(entity, from);
        for (Map.Entry<LightPos, Integer> light : to.entrySet()) {
            Map<Entity, Integer> owners = sources.get(light.getKey());
            if (owners == null) {
                owners = new IdentityHashMap<>();
                sources.put(light.getKey(), owners);
            }
            owners.put(entity, light.getValue());
        }

        for (LightPos pos : from.keySet()) {
            changes.put(pos, getLevel(pos));
        }
        for (LightPos pos : to.keySet()) {
            changes.put(pos, getLevel(pos));
        }
    }

    /**
     * Remove the light sources of an entity
     */
    private void forget(Entity entity, Map<LightPos, Integer> lights) {
        for (LightPos pos : lights.keySet()) {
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
    private int getLevel(LightPos pos) {
        Map<Entity, Integer> owners = sources.get(pos);
        return owners == null ? 0 : Collections.max(owners.values());
    }

    /**
     * Send the changed blocks to all players who know the chunk, no matter if they can see the entity
     */
    private void sendChanges(Map<LightPos, Integer> changes) {
        for (Object object : new ArrayList<Object>(world.playerEntities)) {
            EntityPlayerMP player = (EntityPlayerMP) object;
            Map<LightPos, Integer> visible = new HashMap<>();
            for (Map.Entry<LightPos, Integer> change : changes.entrySet()) {
                LightPos pos = change.getKey();
                if (world.getPlayerManager().isPlayerWatchingChunk(player, pos.x >> 4, pos.z >> 4)) {
                    visible.put(pos, change.getValue());
                }
            }
            if (!visible.isEmpty()) {
                EntityLight.NETWORK.sendTo(new LightMessage(world.provider.dimensionId, visible), player);
            }
        }
    }
}

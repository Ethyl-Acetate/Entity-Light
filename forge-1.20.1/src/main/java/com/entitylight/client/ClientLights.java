// `ClientLights.java`: Applies the light sources from the server to the world of the client
package com.entitylight.client;

import com.entitylight.LightHolder;
import com.entitylight.LightTable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ClientLights {
    // The blocks whose light has to be updated. Some of them wait for their chunk, as it can arrive after the message
    private static final Set<BlockPos> PENDING = new HashSet<>();

    // The blocks in `PENDING` whose light source was removed before the client knew it
    private static final Set<BlockPos> UNKNOWN = new HashSet<>();

    // The world to which the blocks belong
    private static ClientLevel level;

    /**
     * Remember the light sources that the server sent
     */
    public static void receive(Map<BlockPos, Integer> lights) {
        LightTable table = getTable();
        // The player left the world in the meantime
        if (table == null) {
            return;
        }

        for (Map.Entry<BlockPos, Integer> light : lights.entrySet()) {
            // Check if the server removed a light source that we do not have
            if (light.getValue() == 0 && table.get(light.getKey()) == 0) {
                UNKNOWN.add(light.getKey());
            }
            table.set(light.getKey(), light.getValue());
            PENDING.add(light.getKey());
        }
    }

    /**
     * Update the light after all packets of this tick
     */
    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        LightTable table = getTable();
        if (event.phase != TickEvent.Phase.END || table == null || PENDING.isEmpty()) {
            return;
        }

        List<BlockPos> blocks = new ArrayList<>();
        Iterator<BlockPos> iterator = PENDING.iterator();
        while (iterator.hasNext()) {
            BlockPos pos = iterator.next();
            if (level.getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) {
                blocks.add(pos);
                iterator.remove();
            }
        }

        if (blocks.isEmpty()) {
            return;
        }

        // The light of new chunks waits in the same queue, so it comes first
        level.queueLightUpdate(() -> update(table, blocks));
    }

    /**
     * Update the light of some blocks whose chunks are loaded
     */
    private static void update(LightTable table, List<BlockPos> blocks) {
        LevelLightEngine engine = level.getChunkSource().getLightEngine();
        // Apply the light of new chunks completely before our updates, Minecraft would overwrite their result otherwise
        engine.runLightUpdates();

        // The chunks around an unknown light source can still contain its light, but the block itself can already be dark.
        // Minecraft only removes light that starts at a bright block, so turn on the light source for a moment
        List<BlockPos> unknown = new ArrayList<>();
        for (BlockPos pos : blocks) {
            if (UNKNOWN.remove(pos) && table.get(pos) == 0) {
                unknown.add(pos);
                table.set(pos, 15);
                table.update(pos);
            }
        }
        if (!unknown.isEmpty()) {
            engine.runLightUpdates();
            unknown.forEach(pos -> table.set(pos, 0));
        }

        blocks.forEach(table::update);
    }

    /**
     * Start again when the player respawns
     * <br>The client can keep its chunks, but it did not hear about any changes while the player was dead.
     * The server sends all light sources again afterwards
     */
    @SubscribeEvent
    public void onRespawn(ClientPlayerNetworkEvent.Clone event) {
        LightTable table = getTable();
        if (table != null) {
            PENDING.addAll(table.clear());
        }
    }

    /**
     * Update the light of new chunks, as the light of the server can be older than the light sources
     */
    @SubscribeEvent
    public void onChunkLoad(ChunkEvent.Load event) {
        // The integrated server fires this event as well
        if (event.getLevel() instanceof ClientLevel && event.getLevel() == Minecraft.getInstance().level) {
            PENDING.addAll(getTable().getLights(event.getChunk().getPos()).keySet());
        }
    }

    /**
     * Forget the light sources of chunks that the client does not know anymore
     * <br>The server sends them again if the chunk comes back
     */
    @SubscribeEvent
    public void onChunkUnload(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof ClientLevel) {
            ((LightHolder) event.getLevel()).entitylight$getTable().forgetChunk(event.getChunk().getPos());
        }
    }

    /**
     * Get the light sources of the current world, and forget the blocks of the previous world
     * @return the light sources, null if the player is not in a world
     */
    private static LightTable getTable() {
        ClientLevel current = Minecraft.getInstance().level;
        if (level != current) {
            level = current;
            PENDING.clear();
            UNKNOWN.clear();
        }
        return level == null ? null : ((LightHolder) level).entitylight$getTable();
    }
}

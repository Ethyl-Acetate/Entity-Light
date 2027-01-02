// `EntityLight.java`: The main class of the mod, connects the events of the game with our light sources
package com.entitylight;

import com.entitylight.client.ClientLights;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.HashMap;
import java.util.Map;

@Mod(EntityLight.ID)
public final class EntityLight {
    // The ID of the mod
    public static final String ID = "entitylight";

    // The server and the client need the same version
    private static final String PROTOCOL = "1";

    // Only used on the server thread
    private final Map<Level, ServerLights> worlds = new HashMap<>();

    /**
     * Constructor
     * <br>Registers all events
     */
    public EntityLight(IEventBus bus) {
        bus.addListener(this::onRegisterPayloads);
        NeoForge.EVENT_BUS.register(this);
        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            NeoForge.EVENT_BUS.register(new ClientLights());
        }
    }

    /**
     * Register the message that sends the light sources to the clients
     * <br>It is handled in the same order as the packets of Minecraft, so the client is always in the right dimension
     */
    private void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar(PROTOCOL).playToClient(LightMessage.TYPE, LightMessage.CODEC,
                (message, context) -> ClientLights.receive(message.lights()));
    }

    /**
     * Clean up before the worlds are saved for the last time
     */
    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        for (ServerLights lights : worlds.values()) {
            lights.stop();
        }
    }

    /**
     * Start watching new entities, this includes the ones that are loaded together with a chunk
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel) {
            getLights(event.getLevel()).add(event.getEntity());
        }
    }

    /**
     * Remove the light of players at once
     * <br>If nobody else is around, the chunk is unloaded and saved before the next tick ends
     */
    @SubscribeEvent
    public void onEntityLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel && event.getEntity() instanceof ServerPlayer) {
            getLights(event.getLevel()).remove((ServerPlayer) event.getEntity());
        }
    }

    /**
     * Update the light after all entities have moved
     */
    @SubscribeEvent
    public void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel) {
            getLights(event.getLevel()).tick();
        }
    }

    /**
     * A player received a chunk, so send the light sources as well
     */
    @SubscribeEvent
    public void onChunkWatch(ChunkWatchEvent.Sent event) {
        getLights(event.getLevel()).sendChunk(event.getPlayer(), event.getPos());
    }

    /**
     * Remember which chunks are loaded
     */
    @SubscribeEvent
    public void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel) {
            getLights((Level) event.getLevel()).load(event.getChunk().getPos());
        }
    }

    /**
     * Forget the chunks that are not loaded anymore
     */
    @SubscribeEvent
    public void onChunkUnload(ChunkEvent.Unload event) {
        // The last chunks are unloaded after their world, do not create its light sources again
        if (event.getLevel() instanceof ServerLevel && worlds.containsKey(event.getLevel())) {
            getLights((Level) event.getLevel()).unload(event.getChunk().getPos());
        }
    }

    /**
     * Forget the worlds that are not loaded anymore
     */
    @SubscribeEvent
    public void onLevelUnload(LevelEvent.Unload event) {
        // The client has its own worlds on another thread
        if (event.getLevel() instanceof ServerLevel) {
            worlds.remove(event.getLevel());
        }
    }

    /**
     * Get the light sources of a server world, they are created if necessary
     */
    private ServerLights getLights(Level level) {
        return worlds.computeIfAbsent(level, k -> new ServerLights((ServerLevel) k));
    }
}

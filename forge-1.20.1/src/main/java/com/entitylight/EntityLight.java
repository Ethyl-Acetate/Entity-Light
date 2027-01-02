// `EntityLight.java`: The main class of the mod, connects the events of the game with our light sources
package com.entitylight;

import com.entitylight.client.ClientLights;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.ChunkWatchEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@Mod(EntityLight.ID)
public final class EntityLight {
    // The ID of the mod
    public static final String ID = "entitylight";

    // The server and the client need the same version
    private static final String PROTOCOL = "1";

    // Sends the light sources to the clients
    public static final SimpleChannel NETWORK = NetworkRegistry.newSimpleChannel(new ResourceLocation(ID, "main"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    // Only used on the server thread
    private final Map<Level, ServerLights> worlds = new HashMap<>();

    /**
     * Constructor
     * <br>Registers the message and all events
     */
    public EntityLight() {
        NETWORK.registerMessage(0, LightMessage.class, LightMessage::write, LightMessage::read, LightMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        MinecraftForge.EVENT_BUS.register(this);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            MinecraftForge.EVENT_BUS.register(new ClientLights());
        }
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
    public void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.level instanceof ServerLevel) {
            getLights(event.level).tick();
        }
    }

    /**
     * A player will receive a chunk, so send the light sources as well
     */
    @SubscribeEvent
    public void onChunkWatch(ChunkWatchEvent.Watch event) {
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

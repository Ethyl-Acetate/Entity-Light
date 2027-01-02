// `EntityLight.java`: The main class of the mod, connects the events of the game with our light sources
package com.entitylight;

import com.entitylight.client.ClientLights;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraft.world.server.ServerWorld;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.event.entity.EntityLeaveWorldEvent;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.ChunkWatchEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.server.FMLServerStoppingEvent;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.network.NetworkDirection;
import net.minecraftforge.fml.network.NetworkRegistry;
import net.minecraftforge.fml.network.simple.SimpleChannel;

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
    private final Map<World, ServerLights> worlds = new HashMap<>();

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
    public void onServerStopping(FMLServerStoppingEvent event) {
        for (ServerLights lights : worlds.values()) {
            lights.stop();
        }
    }

    /**
     * Start watching new entities, this includes the ones that are loaded together with a chunk
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onEntityJoin(EntityJoinWorldEvent event) {
        if (event.getWorld() instanceof ServerWorld) {
            getLights(event.getWorld()).add(event.getEntity());
        }
    }

    /**
     * Remove the light of players at once
     * <br>If nobody else is around, the chunk is unloaded and saved before the next tick ends
     */
    @SubscribeEvent
    public void onEntityLeave(EntityLeaveWorldEvent event) {
        if (event.getWorld() instanceof ServerWorld && event.getEntity() instanceof ServerPlayerEntity) {
            getLights(event.getWorld()).remove((ServerPlayerEntity) event.getEntity());
        }
    }

    /**
     * Update the light after all entities have moved
     */
    @SubscribeEvent
    public void onWorldTick(TickEvent.WorldTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.world instanceof ServerWorld) {
            getLights(event.world).tick();
        }
    }

    /**
     * A player will receive a chunk, so send the light sources as well
     */
    @SubscribeEvent
    public void onChunkWatch(ChunkWatchEvent.Watch event) {
        getLights(event.getWorld()).sendChunk(event.getPlayer(), event.getPos());
    }

    /**
     * Remember which chunks are loaded
     */
    @SubscribeEvent
    public void onChunkLoad(ChunkEvent.Load event) {
        if (event.getWorld() instanceof ServerWorld) {
            getLights((World) event.getWorld()).load(event.getChunk().getPos());
        }
    }

    /**
     * Forget the chunk before Minecraft removes its entities
     */
    @SubscribeEvent
    public void onChunkUnload(ChunkEvent.Unload event) {
        // The last chunks are unloaded after their world, do not create its light sources again
        if (event.getWorld() instanceof ServerWorld && worlds.containsKey(event.getWorld())) {
            getLights((World) event.getWorld()).unload(event.getChunk().getPos());
        }
    }

    /**
     * Forget the worlds that are not loaded anymore
     */
    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        // The client has its own worlds on another thread
        if (event.getWorld() instanceof ServerWorld) {
            worlds.remove(event.getWorld());
        }
    }

    /**
     * Get the light sources of a server world, they are created if necessary
     */
    private ServerLights getLights(World world) {
        return worlds.computeIfAbsent(world, k -> new ServerLights((ServerWorld) k));
    }
}

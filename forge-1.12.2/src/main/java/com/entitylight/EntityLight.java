// `EntityLight.java`: The main class of the mod, connects the events of the game with our light sources
package com.entitylight;

import com.entitylight.client.ClientLights;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.ChunkWatchEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppingEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import net.minecraftforge.fml.relauncher.Side;

import java.util.HashMap;
import java.util.Map;

@Mod(modid = EntityLight.ID, name = "Entity Light", useMetadata = true)
public final class EntityLight {
    // The ID of the mod
    public static final String ID = "entitylight";

    // Sends the light sources to the clients
    public static final SimpleNetworkWrapper NETWORK = NetworkRegistry.INSTANCE.newSimpleChannel(ID);

    // Only used on the server thread
    private final Map<World, ServerLights> worlds = new HashMap<>();

    /**
     * Register the message and all events
     */
    @Mod.EventHandler
    public void onInit(FMLInitializationEvent event) {
        NETWORK.registerMessage(LightMessage.Handler.class, LightMessage.class, 0, Side.CLIENT);
        MinecraftForge.EVENT_BUS.register(this);
        if (event.getSide() == Side.CLIENT) {
            MinecraftForge.EVENT_BUS.register(new ClientLights());
        }
    }

    /**
     * Clean up before the worlds are saved for the last time
     */
    @Mod.EventHandler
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
        if (event.getWorld() instanceof WorldServer) {
            getLights(event.getWorld()).add(event.getEntity());
        }
    }

    /**
     * Remove the light of players at once when they leave the game
     * <br>If nobody else is around, the chunk is unloaded and saved before the next tick ends
     */
    @SubscribeEvent
    public void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        getLights(event.player.world).remove(event.player);
    }

    /**
     * Update the light after all entities have moved
     */
    @SubscribeEvent
    public void onWorldTick(TickEvent.WorldTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.world instanceof WorldServer) {
            getLights(event.world).tick();
        }
    }

    /**
     * A player received a chunk, so send the light sources as well
     */
    @SubscribeEvent
    public void onChunkWatch(ChunkWatchEvent.Watch event) {
        getLights(event.getPlayer().world).sendChunk(event.getPlayer(), event.getChunkInstance().x, event.getChunkInstance().z);
    }

    /**
     * Check the light of new chunks, as entities in the chunk next to it could have changed
     */
    @SubscribeEvent
    public void onChunkLoad(ChunkEvent.Load event) {
        ((LightHolder) event.getWorld()).entitylight$getTable().checkChunk(event.getChunk().x, event.getChunk().z);
    }

    /**
     * Forget the light sources of chunks that the client does not know anymore
     */
    @SubscribeEvent
    public void onChunkUnload(ChunkEvent.Unload event) {
        // The server sends the light sources again if the chunk comes back, on its own side the entities take care of them
        if (event.getWorld().isRemote) {
            ((LightHolder) event.getWorld()).entitylight$getTable().forgetChunk(event.getChunk().x, event.getChunk().z);
        }
    }

    /**
     * Forget the worlds that are not loaded anymore
     */
    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        // The client has its own worlds on another thread
        if (event.getWorld() instanceof WorldServer) {
            worlds.remove(event.getWorld());
        }
    }

    /**
     * Get the light sources of a server world, they are created if necessary
     */
    private ServerLights getLights(World world) {
        ServerLights lights = worlds.get(world);
        if (lights == null) {
            lights = new ServerLights((WorldServer) world);
            worlds.put(world, lights);
        }
        return lights;
    }
}

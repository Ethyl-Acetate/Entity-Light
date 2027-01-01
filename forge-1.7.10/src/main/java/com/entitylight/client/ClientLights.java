// `ClientLights.java`: Applies the light sources from the server to the world of the client
package com.entitylight.client;

import com.entitylight.LightHolder;
import com.entitylight.LightMessage;
import com.entitylight.LightPos;
import com.entitylight.LightTable;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.world.World;

import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

public final class ClientLights {
    // Filled by the network thread, emptied by the main thread
    private static final Queue<LightMessage> MESSAGES = new ConcurrentLinkedQueue<>();

    /**
     * Remember a message until the end of the tick
     * <br>At that time the client has already processed the chunks that were sent before this message
     */
    public static void receive(LightMessage message) {
        MESSAGES.add(message);
    }

    /**
     * Apply all received messages and update the light
     */
    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        World world = Minecraft.getMinecraft().theWorld;
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (world == null) {
            // Nobody needs the messages of the last server anymore
            MESSAGES.clear();
            return;
        }

        LightTable table = ((LightHolder) world).entitylight$getTable();
        LightMessage message;
        while ((message = MESSAGES.poll()) != null) {
            // The player went to another dimension in the meantime
            if (message.getDimension() != world.provider.dimensionId) {
                continue;
            }
            for (Map.Entry<LightPos, Integer> light : message.getLights().entrySet()) {
                LightPos pos = light.getKey();
                table.set(pos.x, pos.y, pos.z, light.getValue());
            }
        }
        table.update();
    }
}

// `ClientLights.java`: Applies the light sources from the server to the world of the client
package com.entitylight.client;

import com.entitylight.LightHolder;
import com.entitylight.LightMessage;
import com.entitylight.LightTable;
import net.minecraft.client.Minecraft;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.Queue;

public final class ClientLights {
    // The messages of this tick, only used on the main thread
    private static final Queue<LightMessage> MESSAGES = new ArrayDeque<>();

    /**
     * Remember a message until the end of the tick
     * <br>Called on the network thread. The packets of Minecraft wait in the same queue of the main thread,
     * so the client has already processed the dimension and the chunks that were sent before this message
     */
    public static void receive(LightMessage message) {
        Minecraft.getMinecraft().addScheduledTask(() -> {
            MESSAGES.add(message);
        });
    }

    /**
     * Apply all received messages and update the light
     */
    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        World world = Minecraft.getMinecraft().world;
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
            if (message.getDimension() != world.provider.getDimension()) {
                continue;
            }
            for (Map.Entry<BlockPos, Integer> light : message.getLights().entrySet()) {
                // Check if the server removed a light source that we do not have
                if (light.getValue() == 0 && table.get(light.getKey()) == 0) {
                    table.clean(light.getKey());
                }
                table.set(light.getKey(), light.getValue());
            }
        }
        table.update();
    }
}

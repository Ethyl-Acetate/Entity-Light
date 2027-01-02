// `LightMessage.java`: Tells a client the light level of some blocks
package com.entitylight;

import com.entitylight.client.ClientLights;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

public final class LightMessage {
    private final Map<BlockPos, Integer> lights;

    public LightMessage(Map<BlockPos, Integer> lights) {
        this.lights = lights;
    }

    /**
     * Read a message
     */
    public static LightMessage read(FriendlyByteBuf buffer) {
        Map<BlockPos, Integer> lights = new HashMap<>();
        int count = buffer.readVarInt();
        for (int i = 0; i < count; i++) {
            BlockPos pos = buffer.readBlockPos();
            lights.put(pos, (int) buffer.readByte());
        }
        return new LightMessage(lights);
    }

    /**
     * Write this message
     */
    public void write(FriendlyByteBuf buffer) {
        buffer.writeVarInt(lights.size());
        for (Map.Entry<BlockPos, Integer> light : lights.entrySet()) {
            buffer.writeBlockPos(light.getKey());
            buffer.writeByte(light.getValue());
        }
    }

    /**
     * Hand the message over to the main thread, as Forge calls this method on a network thread
     * <br>It runs in the same order as the packets of Minecraft, so the client is always in the right dimension
     */
    public void handle(Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> ClientLights.receive(lights));
        context.get().setPacketHandled(true);
    }
}

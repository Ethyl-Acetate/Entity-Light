// `LightMessage.java`: Tells a client the light level of some blocks
package com.entitylight;

import com.entitylight.client.ClientLights;
import io.netty.buffer.ByteBuf;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

import java.util.HashMap;
import java.util.Map;

public final class LightMessage implements IMessage {
    private int dimension;
    private Map<BlockPos, Integer> lights;

    /**
     * Constructor
     * <br>Only for Forge, which needs an empty message before reading it
     */
    public LightMessage() {
    }

    public LightMessage(int dimension, Map<BlockPos, Integer> lights) {
        this.dimension = dimension;
        this.lights = lights;
    }

    public int getDimension() {
        return dimension;
    }

    public Map<BlockPos, Integer> getLights() {
        return lights;
    }

    /**
     * Write this message
     */
    @Override
    public void toBytes(ByteBuf buffer) {
        buffer.writeInt(dimension);
        buffer.writeInt(lights.size());
        for (Map.Entry<BlockPos, Integer> light : lights.entrySet()) {
            BlockPos pos = light.getKey();
            buffer.writeLong(pos.toLong());
            buffer.writeByte(light.getValue());
        }
    }

    /**
     * Read this message
     */
    @Override
    public void fromBytes(ByteBuf buffer) {
        dimension = buffer.readInt();
        int count = buffer.readInt();
        lights = new HashMap<>();
        for (int i = 0; i < count; i++) {
            BlockPos pos = BlockPos.fromLong(buffer.readLong());
            lights.put(pos, (int) buffer.readByte());
        }
    }

    public static final class Handler implements IMessageHandler<LightMessage, IMessage> {
        /**
         * Hand the message over to the main thread, as Forge calls this method on a network thread
         * @return null, there is no answer
         */
        @Override
        public IMessage onMessage(LightMessage message, MessageContext context) {
            ClientLights.receive(message);
            return null;
        }
    }
}

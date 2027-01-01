// `LightMessage.java`: Tells a client the light level of some blocks
package com.entitylight;

import com.entitylight.client.ClientLights;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

import java.util.HashMap;
import java.util.Map;

public final class LightMessage implements IMessage {
    private int dimension;
    private Map<LightPos, Integer> lights;

    /**
     * Constructor
     * <br>Only for Forge, which needs an empty message before reading it
     */
    public LightMessage() {
    }

    public LightMessage(int dimension, Map<LightPos, Integer> lights) {
        this.dimension = dimension;
        this.lights = lights;
    }

    public int getDimension() {
        return dimension;
    }

    public Map<LightPos, Integer> getLights() {
        return lights;
    }

    /**
     * Write this message
     */
    @Override
    public void toBytes(ByteBuf buffer) {
        buffer.writeInt(dimension);
        buffer.writeInt(lights.size());
        for (Map.Entry<LightPos, Integer> light : lights.entrySet()) {
            LightPos pos = light.getKey();
            buffer.writeInt(pos.x);
            buffer.writeByte(pos.y);
            buffer.writeInt(pos.z);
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
            LightPos pos = new LightPos(buffer.readInt(), buffer.readUnsignedByte(), buffer.readInt());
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

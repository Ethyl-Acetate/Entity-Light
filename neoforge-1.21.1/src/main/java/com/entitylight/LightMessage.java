// `LightMessage.java`: Tells a client the light level of some blocks
package com.entitylight;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

public record LightMessage(Map<BlockPos, Integer> lights) implements CustomPacketPayload {
    // The ID of this message
    public static final Type<LightMessage> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(EntityLight.ID, "lights"));

    // Reads and writes this message
    public static final StreamCodec<RegistryFriendlyByteBuf, LightMessage> CODEC = StreamCodec.composite(
            ByteBufCodecs.map(HashMap::new, BlockPos.STREAM_CODEC, ByteBufCodecs.VAR_INT), LightMessage::lights, LightMessage::new);

    @Override
    public Type<LightMessage> type() {
        return TYPE;
    }
}

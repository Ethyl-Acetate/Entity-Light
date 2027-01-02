// `BlockStateMixin.java`: Makes blocks shine where an entity emits light, this is the whole trick of the mod
package com.entitylight.mixin;

import com.entitylight.LightHolder;
import com.entitylight.LightTable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.common.extensions.IBlockStateExtension;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(BlockState.class)
public abstract class BlockStateMixin implements IBlockStateExtension {
    /**
     * Returns the light of the block or the light of the entities in it, whichever is brighter
     * <br>The light engine asks this method how bright a block is. It comes from NeoForge and knows the position,
     * and as only the interface has it, we can simply override it
     */
    @Override
    public int getLightEmission(BlockGetter reader, BlockPos pos) {
        BlockState state = (BlockState) (Object) this;
        int blockLevel = state.getBlock().getLightEmission(state, reader, pos);

        // The light engine passes a chunk. The renderer passes a copy of some chunks, but it reads the finished light anyway
        Object world = reader instanceof LevelChunk ? ((LevelChunk) reader).getLevel() : reader;
        if (!(world instanceof LightHolder)) {
            return blockLevel;
        }
        LightTable table = ((LightHolder) world).entitylight$getTable();
        if (table == null) {
            return blockLevel;
        }

        // Light can not get out of an opaque block
        int entityLevel = table.get(pos);
        return entityLevel > blockLevel && state.getLightBlock(reader, pos) < 15 ? entityLevel : blockLevel;
    }
}

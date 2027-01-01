// `BlockMixin.java`: Makes blocks shine where an entity emits light, this is the whole trick of the mod
package com.entitylight.mixin;

import com.entitylight.LightHolder;
import com.entitylight.LightTable;
import net.minecraft.block.Block;
import net.minecraft.world.IBlockAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Block.class)
public abstract class BlockMixin {
    /**
     * Add the light of entities to the light of the block
     * <br>The light engine asks this method how bright a block is. As the method comes from Forge and knows the position,
     * lighting engines of other mods use it as well
     */
    @Inject(method = "getLightValue(Lnet/minecraft/world/IBlockAccess;III)I", at = @At("RETURN"), cancellable = true, remap = false)
    private void entitylight$addEntityLight(IBlockAccess access, int x, int y, int z, CallbackInfoReturnable<Integer> info) {
        // The renderer passes a copy of some chunks instead of the world, it reads the finished light anyway
        if (!(access instanceof LightHolder)) {
            return;
        }

        LightTable table = ((LightHolder) access).entitylight$getTable();
        if (table == null) {
            return;
        }

        int level = table.get(x, y, z);
        // Light can not get out of an opaque block
        if (level > info.getReturnValueI() && ((Block) (Object) this).getLightOpacity(access, x, y, z) < 15) {
            info.setReturnValue(level);
        }
    }
}

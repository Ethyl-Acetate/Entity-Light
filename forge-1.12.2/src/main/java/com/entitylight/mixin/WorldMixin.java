// `WorldMixin.java`: Stores the light sources directly in the world, so finding them costs almost nothing
package com.entitylight.mixin;

import com.entitylight.LightHolder;
import com.entitylight.LightTable;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(World.class)
public abstract class WorldMixin implements LightHolder {
    @Unique
    private final LightTable entitylight$table = new LightTable((World) (Object) this);

    /**
     * Returns the light sources of this world
     * @return the table, null while the constructor of the world is still running
     */
    @Override
    public LightTable entitylight$getTable() {
        return this.entitylight$table;
    }
}

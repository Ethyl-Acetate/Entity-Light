// `LevelMixin.java`: Stores the light sources directly in the world, so finding them costs almost nothing
package com.entitylight.mixin;

import com.entitylight.LightHolder;
import com.entitylight.LightTable;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Level.class)
public abstract class LevelMixin implements LightHolder {
    @Unique
    private final LightTable entitylight$table = new LightTable((Level) (Object) this);

    /**
     * Returns the light sources of this world
     * @return the table, null while the constructor of the world is still running
     */
    @Override
    public LightTable entitylight$getTable() {
        return this.entitylight$table;
    }
}

// `LightProvider.java`: Decides from which blocks an entity emits light
package com.entitylight.api;

import net.minecraft.world.entity.Entity;

public interface LightProvider<E extends Entity> {
    /**
     * Report the light of the given entity
     * <br>Called on the server once per tick for each loaded entity, so it should be fast
     */
    void addLights(E entity, LightOutput output);
}

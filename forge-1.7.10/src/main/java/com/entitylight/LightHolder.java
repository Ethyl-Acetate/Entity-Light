// `LightHolder.java`: Added to each `World` by a mixin, gives access to the light sources of this world
package com.entitylight;

public interface LightHolder {
    LightTable entitylight$getTable();
}

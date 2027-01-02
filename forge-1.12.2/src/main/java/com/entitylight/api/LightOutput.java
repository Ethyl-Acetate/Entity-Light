// `LightOutput.java`: Receives the blocks from which an entity emits light
package com.entitylight.api;

public interface LightOutput {
    /**
     * Emit light from a block, can be called for several blocks
     * <br>If a block gets more than one light level, the brightest one wins
     * @param level The light level, from 1 to 15
     */
    void add(int x, int y, int z, int level);
}

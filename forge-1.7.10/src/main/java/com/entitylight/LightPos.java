// `LightPos.java`: The position of a block, can be used as a key
package com.entitylight;

public final class LightPos {
    public final int x;
    public final int y;
    public final int z;

    public LightPos(int x, int y, int z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /**
     * Two positions are equal if all coordinates are the same
     */
    @Override
    public boolean equals(Object other) {
        if (!(other instanceof LightPos)) {
            return false;
        }
        LightPos pos = (LightPos) other;
        return x == pos.x && y == pos.y && z == pos.z;
    }

    /**
     * Mix all coordinates
     */
    @Override
    public int hashCode() {
        return (x * 31 + z) * 31 + y;
    }
}

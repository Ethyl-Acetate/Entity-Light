// `EntityLightDemo.java`: A small mod to try out the library, it lets paintings, minecarts and players glow
package com.entitylight.demo;

import com.entitylight.api.EntityLights;
import com.entitylight.api.LightOutput;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.PaintingEntity;
import net.minecraft.entity.item.minecart.AbstractMinecartEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.fml.common.Mod;

@Mod(EntityLightDemo.ID)
public final class EntityLightDemo {
    // The ID of the mod
    public static final String ID = "entitylight_demo";

    // The light level of all entities, as bright as glowstone
    private static final int LIGHT_LEVEL = 15;

    /**
     * Constructor
     * <br>Connects the vanilla entities with their light
     */
    public EntityLightDemo() {
        EntityLights.register(PaintingEntity.class, EntityLightDemo::addPainting);
        // This includes minecarts with chests, furnaces and so on
        EntityLights.register(AbstractMinecartEntity.class, EntityLightDemo::addCenter);
        EntityLights.register(PlayerEntity.class, EntityLightDemo::addPlayer);
    }

    /**
     * Let a painting shine from every block it covers
     */
    private static void addPainting(PaintingEntity painting, LightOutput output) {
        // The box ends exactly where the next block starts, so make it a bit smaller to not include that block
        AxisAlignedBB box = painting.getBoundingBox().deflate(0.01);
        int maxX = MathHelper.floor(box.maxX);
        int maxY = MathHelper.floor(box.maxY);
        int maxZ = MathHelper.floor(box.maxZ);
        for (int x = MathHelper.floor(box.minX); x <= maxX; x++) {
            for (int y = MathHelper.floor(box.minY); y <= maxY; y++) {
                for (int z = MathHelper.floor(box.minZ); z <= maxZ; z++) {
                    output.add(x, y, z, LIGHT_LEVEL);
                }
            }
        }
    }

    /**
     * Let an entity shine from the block in which its center is
     */
    private static void addCenter(Entity entity, LightOutput output) {
        addBlock(entity, (entity.getBoundingBox().minY + entity.getBoundingBox().maxY) / 2, output);
    }

    /**
     * Let a player shine from the eyes, no matter what they hold
     * <br>The feet could be inside of a slab or another block that stops the light
     */
    private static void addPlayer(PlayerEntity player, LightOutput output) {
        addBlock(player, player.getEyeY(), output);
    }

    /**
     * Helper to emit light from the block at the given height
     */
    private static void addBlock(Entity entity, double y, LightOutput output) {
        output.add(MathHelper.floor(entity.getX()), MathHelper.floor(y), MathHelper.floor(entity.getZ()), LIGHT_LEVEL);
    }
}

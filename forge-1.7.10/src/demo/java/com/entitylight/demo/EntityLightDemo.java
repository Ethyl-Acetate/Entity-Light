// `EntityLightDemo.java`: A small mod to try out the library, it lets paintings, minecarts and players glow
package com.entitylight.demo;

import com.entitylight.api.EntityLights;
import com.entitylight.api.LightOutput;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityMinecart;
import net.minecraft.entity.item.EntityPainting;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;

@Mod(modid = EntityLightDemo.ID, name = "Entity Light Demo", useMetadata = true, dependencies = "required-after:entitylight")
public final class EntityLightDemo {
    // The ID of the mod
    public static final String ID = "entitylight_demo";

    // The light level of all entities, as bright as glowstone
    private static final int LIGHT_LEVEL = 15;

    /**
     * Connect the vanilla entities with their light
     */
    @Mod.EventHandler
    public void onInit(FMLInitializationEvent event) {
        EntityLights.register(EntityPainting.class, EntityLightDemo::addPainting);
        // This includes minecarts with chests, furnaces and so on
        EntityLights.register(EntityMinecart.class, EntityLightDemo::addCenter);
        EntityLights.register(EntityPlayer.class, EntityLightDemo::addPlayer);
    }

    /**
     * Let a painting shine from every block it covers
     */
    private static void addPainting(EntityPainting painting, LightOutput output) {
        AxisAlignedBB box = painting.boundingBox;
        int maxX = MathHelper.floor_double(box.maxX);
        int maxY = MathHelper.floor_double(box.maxY);
        int maxZ = MathHelper.floor_double(box.maxZ);
        for (int x = MathHelper.floor_double(box.minX); x <= maxX; x++) {
            for (int y = MathHelper.floor_double(box.minY); y <= maxY; y++) {
                for (int z = MathHelper.floor_double(box.minZ); z <= maxZ; z++) {
                    output.add(x, y, z, LIGHT_LEVEL);
                }
            }
        }
    }

    /**
     * Let an entity shine from the block in which its center is
     */
    private static void addCenter(Entity entity, LightOutput output) {
        addBlock(entity, (entity.boundingBox.minY + entity.boundingBox.maxY) / 2, output);
    }

    /**
     * Let a player shine from the eyes, no matter what they hold
     * <br>The feet could be inside of a slab or another block that stops the light
     */
    private static void addPlayer(EntityPlayer player, LightOutput output) {
        addBlock(player, player.boundingBox.minY + player.getEyeHeight(), output);
    }

    /**
     * Helper to emit light from the block at the given height
     */
    private static void addBlock(Entity entity, double y, LightOutput output) {
        output.add(MathHelper.floor_double(entity.posX), MathHelper.floor_double(y), MathHelper.floor_double(entity.posZ), LIGHT_LEVEL);
    }
}

// `SelfTestMod.java`: Starts the automatic in-game check as soon as the main menu is open
package com.entitylight.selftest;

import com.entitylight.api.EntityLights;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.entity.item.EntityMinecartEmpty;
import net.minecraft.entity.item.EntityPainting;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;

@Mod(modid = "entitylight_selftest", name = "Entity Light Self Test", version = "1", dependencies = "required-after:entitylight;after:entitylight_demo")
public final class SelfTestMod {
    // The light level of a minecart, different from the paintings
    static final int MINECART_LEVEL = 12;

    private final SelfTest test = new SelfTest();
    private boolean started;

    /**
     * Let vanilla entities emit light, a painting shines from every block it covers
     */
    @Mod.EventHandler
    public void onInit(FMLInitializationEvent event) {
        FMLCommonHandler.instance().bus().register(this);
        // The demo mod registers its own entities, and this is what we want to test then
        if (SelfTest.IS_DEMO) {
            return;
        }

        EntityLights.register(EntityPainting.class, (painting, output) -> {
            AxisAlignedBB box = painting.boundingBox;
            for (int x = MathHelper.floor_double(box.minX); x <= MathHelper.floor_double(box.maxX); x++) {
                for (int y = MathHelper.floor_double(box.minY); y <= MathHelper.floor_double(box.maxY); y++) {
                    for (int z = MathHelper.floor_double(box.minZ); z <= MathHelper.floor_double(box.maxZ); z++) {
                        output.add(x, y, z, 15);
                    }
                }
            }
        });
        EntityLights.register(EntityMinecartEmpty.class, (cart, output) -> output.add(MathHelper.floor_double(cart.posX),
                MathHelper.floor_double(cart.boundingBox.minY + 0.1), MathHelper.floor_double(cart.posZ), MINECART_LEVEL));
    }

    /**
     * Start the test once
     */
    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (!started && Minecraft.getMinecraft().currentScreen instanceof GuiMainMenu) {
            started = true;
            new Thread(test, "SelfTest").start();
        }
    }

    /**
     * Run the actions of the test on the server thread
     */
    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            test.runServerActions();
        }
    }
}

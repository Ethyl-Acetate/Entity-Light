// `SelfTestMod.java`: Starts the automatic in-game check as soon as the main menu is open
package com.entitylight.selftest;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

@Mod(modid = "entitylight_selftest", name = "Entity Light Self Test", version = "1", dependencies = "required-after:entitylight_demo")
public final class SelfTestMod {
    private boolean started;

    /**
     * Wait for the main menu
     */
    @Mod.EventHandler
    public void onInit(FMLInitializationEvent event) {
        MinecraftForge.EVENT_BUS.register(this);
    }

    /**
     * Start the test once
     */
    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (!started && Minecraft.getMinecraft().currentScreen instanceof GuiMainMenu) {
            started = true;
            new Thread(new SelfTest(), "SelfTest").start();
        }
    }
}

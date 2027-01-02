// `SelfTestMod.java`: Starts the automatic in-game check as soon as the main menu is open
package com.entitylight.selftest;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.MainMenuScreen;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod("entitylight_selftest")
public final class SelfTestMod {
    private boolean started;

    /**
     * Constructor
     * <br>Waits for the main menu
     */
    public SelfTestMod() {
        MinecraftForge.EVENT_BUS.register(this);
    }

    /**
     * Start the test once
     */
    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (!started && Minecraft.getInstance().screen instanceof MainMenuScreen) {
            started = true;
            new Thread(new SelfTest(), "SelfTest").start();
        }
    }
}

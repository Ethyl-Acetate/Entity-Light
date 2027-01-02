// `SelfTestMod.java`: Starts the automatic in-game check as soon as the main menu is open
package com.entitylight.selftest;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

@Mod("entitylight_selftest")
public final class SelfTestMod {
    private boolean started;

    /**
     * Constructor
     * <br>Waits for the main menu
     */
    public SelfTestMod() {
        NeoForge.EVENT_BUS.register(this);
    }

    /**
     * Start the test once
     */
    @SubscribeEvent
    public void onClientTick(ClientTickEvent.Post event) {
        if (!started && Minecraft.getInstance().screen instanceof TitleScreen) {
            started = true;
            new Thread(new SelfTest(), "SelfTest").start();
        }
    }
}

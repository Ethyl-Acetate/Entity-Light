// `EmptyScreen.java`: An invisible screen, so the test does not catch the mouse of the developer
package com.entitylight.selftest;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class EmptyScreen extends Screen {
    EmptyScreen() {
        super(Component.empty());
    }

    /**
     * Draw nothing, the world should be visible on the screenshots
     */
    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTicks) {
    }

    /**
     * Do not blur the world
     */
    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTicks) {
    }

    /**
     * Keep the server running
     */
    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

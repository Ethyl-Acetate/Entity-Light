// `EmptyScreen.java`: An invisible screen, so the test does not catch the mouse of the developer
package com.entitylight.selftest;

import net.minecraft.client.gui.GuiScreen;

final class EmptyScreen extends GuiScreen {
    /**
     * Draw nothing, the world should be visible on the screenshots
     */
    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
    }

    /**
     * Keep the server running
     */
    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
